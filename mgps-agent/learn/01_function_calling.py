"""
Step 1 of the MGPS AI assistant: the agent loop, by hand.

The whole idea of an "agent" fits in this file:

    1. Send the question to the model, plus a list of functions it may ask us to run.
    2. The model either answers, or replies "please call attendance_summary(...)".
    3. We run that function ourselves (the model never touches our system) and send the result back.
    4. Repeat until the model answers in words.

Later steps replace the pieces, not the idea:
    - the functions move into an MCP server inside the Spring Boot backend (step 2),
    - Google's ADK runs this loop for us and adds sessions, streaming and callbacks (step 3).

Free-tier rule: Google may use free-tier requests to improve its products, so these
functions return totals only (per-class percentages, dates). No child's name, phone or
any other personal detail is ever sent to the model.

Run on the server (it signs in to the local app as the demo branch admin):

    ~/mgpsv2/ai-venv/bin/python mgps-agent/learn/01_function_calling.py "Which class had the lowest attendance last month?"
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import date

from google import genai
from google.genai import types

API = os.environ.get("MGPS_API", "http://127.0.0.1:6080/api")
ENV_FILE = os.path.expanduser("~/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/application/production/.env")
CREDS_FILE = os.path.expanduser("~/mgpsv2/demo-credentials.txt")
ADMIN_EMAIL = os.environ.get("MGPS_ADMIN_EMAIL", "thinkvalleysoftwares@gmail.com")
MODEL = os.environ.get("GEMINI_MODEL", "gemini-flash-latest")


# --------------------------------------------------------------------------- plumbing

def env_value(key: str) -> str:
    """Reads one value from the server .env without printing or exporting anything."""
    if os.environ.get(key):
        return os.environ[key]
    with open(ENV_FILE) as f:
        for line in f:
            if line.startswith(key + "="):
                return line.rstrip("\n").split("=", 1)[1].strip().strip("\"'")
    raise SystemExit(f"{key} is not set in {ENV_FILE}")


def call_app(method: str, path: str, token: str | None = None, body: dict | None = None):
    req = urllib.request.Request(
        API + path, method=method,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read())["data"]


def sign_in() -> tuple[str, str]:
    """Signs in as the demo branch admin; the password is read from the server's credentials file."""
    with open(CREDS_FILE) as f:
        for line in f:
            words = line.split()
            if ADMIN_EMAIL in words:
                password = words[words.index(ADMIN_EMAIL) + 1]
                break
        else:
            raise SystemExit(f"No credentials for {ADMIN_EMAIL}")
    data = call_app("POST", "/auth/login", body={"email": ADMIN_EMAIL, "password": password})
    return data["accessToken"], data["profile"]["schoolId"]


TOKEN, SCHOOL_ID = sign_in()


# --------------------------------------------------------------------------- the tools
# Plain Python functions. Each returns totals only: safe to send to a free-tier model.

def attendance_summary(from_date: str, to_date: str) -> dict:
    """Attendance per class between two dates (inclusive), as percentages. No names."""
    r = call_app("GET", f"/reports/attendance?schoolId={SCHOOL_ID}&from={from_date}&to={to_date}", TOKEN)
    return {
        "from": r["from"], "to": r["to"],
        "schoolAveragePercent": r["overallPercent"],
        "classes": [{"class": c["className"], "children": c["students"], "daysMarked": c["daysMarked"],
                     "attendancePercent": c["attendancePercent"]} for c in r["classes"]],
    }


def school_day(on_date: str) -> dict:
    """Whether school is open on a date, and if not, why (holiday name or weekend)."""
    d = call_app("GET", f"/calendar/day?schoolId={SCHOOL_ID}&date={on_date}", TOKEN)
    return {"date": d["date"], "open": d["open"], "reason": d.get("reason"), "term": d.get("term")}


TOOLS = {"attendance_summary": attendance_summary, "school_day": school_day}

# What the model is told about each tool. The descriptions matter: they are how the model
# decides which tool to call and with which arguments.
DECLARATIONS = [
    types.FunctionDeclaration(
        name="attendance_summary",
        description="Attendance percentage for each class and the school average over a date range. "
                    "Use for any question about attendance, absence or which class attends best or worst.",
        parameters_json_schema={
            "type": "object",
            "properties": {
                "from_date": {"type": "string", "description": "First day, YYYY-MM-DD"},
                "to_date": {"type": "string", "description": "Last day, YYYY-MM-DD"},
            },
            "required": ["from_date", "to_date"],
        },
    ),
    types.FunctionDeclaration(
        name="school_day",
        description="Whether the school is open on a given date, and the reason if it is closed "
                    "(holiday, vacation, weekend). Call it day by day to find when school reopens.",
        parameters_json_schema={
            "type": "object",
            "properties": {"on_date": {"type": "string", "description": "The date, YYYY-MM-DD"}},
            "required": ["on_date"],
        },
    ),
]

SYSTEM = (
    f"You help the office of a pre-school answer quick questions. Today is {date.today().isoformat()} "
    f"({date.today():%A}). Use the tools for every fact about the school; never guess numbers. "
    "Answer in one to three short sentences, plain words, Indian date style (e.g. 4 January)."
)


# --------------------------------------------------------------------------- the loop

def ask(question: str, max_turns: int = 8) -> str:
    client = genai.Client(api_key=env_value("GEMINI_API_KEY"))
    config = types.GenerateContentConfig(
        system_instruction=SYSTEM,
        tools=[types.Tool(function_declarations=DECLARATIONS)],
        # We run the loop ourselves, so we can see every step.
        automatic_function_calling=types.AutomaticFunctionCallingConfig(disable=True),
    )
    contents = [types.Content(role="user", parts=[types.Part(text=question)])]
    tokens_in = tokens_out = 0

    for turn in range(1, max_turns + 1):
        started = time.time()
        response = client.models.generate_content(model=MODEL, contents=contents, config=config)
        usage = response.usage_metadata
        tokens_in += usage.prompt_token_count or 0
        tokens_out += (usage.candidates_token_count or 0) + (getattr(usage, "thoughts_token_count", 0) or 0)
        calls = response.function_calls or []
        print(f"\n[turn {turn}] model replied in {time.time() - started:.1f}s "
              f"({'asks for ' + ', '.join(c.name for c in calls) if calls else 'final answer'})")

        if not calls:
            print(f"[usage] {turn} model calls, {tokens_in} tokens in, {tokens_out} tokens out")
            return response.text

        # Keep the model's own turn (with its function calls) in the conversation...
        contents.append(response.candidates[0].content)
        # ...then answer each call with the function's result.
        results = []
        for call in calls:
            args = dict(call.args or {})
            print(f"  -> {call.name}({json.dumps(args)})")
            try:
                result = TOOLS[call.name](**args)
            except (KeyError, TypeError, urllib.error.HTTPError) as e:
                result = {"error": f"{type(e).__name__}: {e}"}
            print(f"  <- {json.dumps(result)[:300]}")
            results.append(types.Part.from_function_response(name=call.name, response={"result": result}))
        contents.append(types.Content(role="user", parts=results))

    return "Stopped: too many steps without an answer."


if __name__ == "__main__":
    q = " ".join(sys.argv[1:]) or "Which class had the lowest attendance last month, and when does school reopen?"
    print(f"Q: {q}")
    print(f"\nA: {ask(q)}")
