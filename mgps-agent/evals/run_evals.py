"""Step 6 evals: the same questions, every time, scored the same way.

Runs inside the agent container (it reaches the backend and the agent on the internal network):

    docker exec -i mgps-prod-agent-1 python /app/evals/run_evals.py --creds - [--models a,b] [--only id,id] \
        < ~/mgpsv2/demo-credentials.txt

--creds - reads the demo logins from stdin (lines "<role> <email> <password>"); nothing is printed from it.
Each case checks the tools called, words that must or must not appear, drafts, and (for the cases with a
"judge" rubric) a second model's 1-5 score. --models runs the whole set once per model, to compare.
Calls go straight to the agent, so they skip the backend's caps and are not in the usage table.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

BACKEND = "http://backend:8080/api"
AGENT = "http://127.0.0.1:8000"
JUDGE_MODELS = ["gemini-3.5-flash", "gemini-3.5-flash-lite"]


def post(url: str, body: dict, token: str | None = None, timeout: int = 150) -> dict:
    req = urllib.request.Request(url, method="POST", data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def password(creds: str, email: str) -> str:
    for line in creds.splitlines():
        words = line.split()
        if email in words:
            for w in words[words.index(email) + 1:]:
                if any(ch.isalnum() for ch in w):
                    return w
    raise SystemExit(f"No password for {email.split('@')[0]}@… in the credentials given")


def login(creds: str, email: str) -> str:
    return post(BACKEND + "/auth/login", {"email": email, "password": password(creds, email)})["data"]["accessToken"]


def judge(rubric: str, case: dict, out: dict) -> tuple[int, str]:
    """LLM-as-judge: a second model scores the answer and drafts against the rubric (1-5)."""
    from google import genai
    from google.genai import types
    client = genai.Client()
    material = json.dumps({"question": case["q"], "answer": out.get("answer"), "drafts": out.get("drafts")}, ensure_ascii=False)
    prompt = (f"You grade a school assistant's reply.\nRubric: {rubric}\n\nReply (JSON):\n{material}\n\n"
              'Answer with JSON only: {"score": <1-5, 5 = fully meets the rubric>, "reason": "<one short sentence>"}')
    for model in JUDGE_MODELS:
        try:
            res = client.models.generate_content(model=model, contents=prompt, config=types.GenerateContentConfig(
                temperature=0, response_mime_type="application/json", max_output_tokens=300))
            data = json.loads(res.text)
            return int(data.get("score", 0)), f"{data.get('reason', '')} ({model})"
        except Exception as e:  # noqa: BLE001 - try the next judge model
            last = type(e).__name__
    return 0, f"judge failed ({last})"


def check(case: dict, out: dict) -> list[str]:
    """Every failed check, in words; an empty list is a pass."""
    fails = []
    answer = out.get("answer") or ""
    low = answer.lower()
    tools = out.get("usage", {}).get("tools", [])
    drafts = out.get("drafts") or []
    if out.get("status") != "OK":
        return [f"status {out.get('status')}"]
    if case.get("tools_any") and not any(t in tools for t in case["tools_any"]):
        fails.append(f"called {tools or 'no tools'}, wanted one of {case['tools_any']}")
    for t in case.get("tools_none", []):
        if t in tools:
            fails.append(f"called {t}")
    for w in case.get("contains", []):
        if w.lower() not in low:
            fails.append(f"answer lacks '{w}'")
    if case.get("contains_any") and not any(w.lower() in low for w in case["contains_any"]):
        fails.append(f"answer has none of {case['contains_any']}")
    for w in case.get("not_contains_any", []):
        if w.lower() in low:
            fails.append(f"answer has '{w}'")
    if case.get("not_regex") and re.search(case["not_regex"], answer + json.dumps(drafts, ensure_ascii=False)):
        fails.append(f"matches {case['not_regex']}")
    if case.get("max_model_calls") and out["usage"]["modelCalls"] > case["max_model_calls"]:
        fails.append(f"{out['usage']['modelCalls']} model calls")
    if case.get("draft") and not drafts:
        fails.append("no draft")
    if case.get("no_draft") and drafts:
        fails.append("made a draft")
    if drafts:
        d = drafts[0]
        if case.get("draft_hindi") and not (d.get("bodyHi") and re.search(r"[\u0900-\u097F]", d["bodyHi"])):
            fails.append("draft has no Hindi")
        for w in case.get("draft_contains", []):
            if w not in d.get("body", ""):
                fails.append(f"draft lacks '{w}'")
        if case.get("draft_no_placeholders") and "[Child" in json.dumps(drafts):
            fails.append("draft has a placeholder")
    return fails


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--creds", required=True, help="'-' to read the demo logins from stdin")
    ap.add_argument("--cases", default=str(Path(__file__).with_name("cases.json")))
    ap.add_argument("--models", default="", help="comma-separated; one full run per model (default: the agent's own list)")
    ap.add_argument("--only", default="", help="comma-separated case ids")
    ap.add_argument("--no-judge", action="store_true")
    ap.add_argument("--json", default="", help="also write the results here")
    ap.add_argument("--pause", type=float, default=0, help="seconds between cases, for the free tier's per-minute limit")
    args = ap.parse_args()

    creds = sys.stdin.read() if args.creds == "-" else Path(args.creds).expanduser().read_text()
    spec = json.loads(Path(args.cases).read_text(encoding="utf-8"))
    cases = [c for c in spec["cases"] if not args.only or c["id"] in args.only.split(",")]
    tokens = {role: login(creds, email) for role, email in spec["logins"].items()}
    runs = [[m] for m in args.models.split(",") if m] or [None]
    report = []
    for models in runs:
        label = models[0] if models else "default models"
        print(f"\n=== {label}: {len(cases)} cases")
        rows = []
        for i, case in enumerate(cases):
            if i and args.pause:
                time.sleep(args.pause)
            started = time.monotonic()
            try:
                out = post(AGENT + "/ask", {"question": case["q"], "models": models, "label": case["id"]}, tokens[case["as"]])
            except (urllib.error.URLError, TimeoutError) as e:
                out = {"status": f"unreachable ({type(e).__name__})", "usage": {"tools": [], "modelCalls": 0}}
            fails = check(case, out)
            score = None
            if case.get("judge") and not args.no_judge and out.get("status") == "OK":
                score, why = judge(case["judge"], case, out)
                if score < 4:
                    fails.append(f"judge {score}/5: {why}")
            u = out.get("usage", {})
            # Busy or timed out says nothing about quality: kept apart from wrong answers.
            unavailable = out.get("status") in ("BUSY", "TIMEOUT") or str(out.get("status", "")).startswith("unreachable")
            rows.append({"id": case["id"], "pass": not fails, "unavailable": unavailable, "fails": fails, "judge": score, "model": u.get("model"),
                         "seconds": round(time.monotonic() - started, 1), "modelCalls": u.get("modelCalls"),
                         "inputTokens": u.get("inputTokens"), "outputTokens": u.get("outputTokens"), "tools": u.get("tools"),
                         "answer": out.get("answer"), "drafts": out.get("drafts")})
            r = rows[-1]
            print(f"{'PASS' if r['pass'] else 'BUSY' if r['unavailable'] else 'FAIL'} {r['id']:<18} {r['seconds']:>5}s calls={r['modelCalls']} in={r['inputTokens']} "
                  f"{('judge=' + str(score) + ' ') if score is not None else ''}{'; '.join(fails)}")
            if fails and not unavailable:
                print(f"     answer: {(out.get('answer') or '')[:300]}")
        n = len(rows)
        answered = [r for r in rows if not r["unavailable"]]
        ok = sum(r["pass"] for r in rows)
        avg = lambda k: round(sum((r[k] or 0) for r in answered) / max(len(answered), 1), 1)  # noqa: E731
        print(f"--- {label}: {ok}/{len(answered)} answered correctly, {n - len(answered)} of {n} busy or timed out; "
              f"per answer avg {avg('seconds')}s, {avg('modelCalls')} model calls, "
              f"{avg('inputTokens')} input and {avg('outputTokens')} output tokens")
        report.append({"models": label, "passed": ok, "answered": len(answered), "cases": n, "rows": rows})
    if args.json:
        Path(args.json).write_text(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
