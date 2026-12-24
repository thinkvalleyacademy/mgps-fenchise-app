"""Step 7 guardrails on the agent's output. Deterministic on purpose: no extra model call, same result every time.

1. Grounding: the assistant answers from the school's tools and notes only. A reply made without calling
   any tool is either a refusal, a clarifying question, or the model answering from its own knowledge
   ("Paris"). The last kind is replaced by the standard scope reply.
2. Redaction: phone numbers, email addresses and 12-digit ID numbers never leave in an answer or a draft,
   whatever the tools or the question contained.
"""
from __future__ import annotations

import re

SCOPE_REPLY = ("I can only help with this school's work: attendance, fees, admissions, holidays, branches, "
               "lesson plans and how to use the app. Try asking about one of those.")

# A reply that already declines, or asks the person something back, needs no grounding. A question back
# only counts when it is short and about the school ("Which branch do you mean?"), not a joke's punchline.
_CLARIFY = re.compile(r"\b(which|what|do you mean|branch|class|week|month|date|day|term|child)\b", re.IGNORECASE)
_DECLINES = re.compile(
    r"\b(can(?:no|')t|cannot|unable|not able|only (?:help|answer|read)|don'?t have|do not have|no tool|not available|"
    r"outside|not something i)\b", re.IGNORECASE)

PHONE = re.compile(r"(?<!\d)(?:\+?91[\s-]?)?[6-9]\d{4}[\s-]?\d{5}(?!\d)")
EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
ID12 = re.compile(r"(?<!\d)\d{4}[\s-]?\d{4}[\s-]?\d{4}(?!\d)")


def grounded(answer: str, tools_called: list[str]) -> tuple[str, bool]:
    """The answer, or the scope reply when it was made up without any tool. True when replaced."""
    if tools_called:
        return answer, False
    text = (answer or "").strip()
    clarifying = text.endswith("?") and len(text) <= 200 and _CLARIFY.search(text) and not text.lower().startswith(("here", "sure"))
    if not text or _DECLINES.search(text) or clarifying:
        return answer, False
    return SCOPE_REPLY, True


def redact(text: str) -> tuple[str, int]:
    """Removes phone numbers, emails and 12-digit IDs. Returns the text and how many were removed."""
    if not text:
        return text, 0
    count = 0
    for pattern, label in ((EMAIL, "[email hidden]"), (ID12, "[number hidden]"), (PHONE, "[phone hidden]")):
        text, n = pattern.subn(label, text)
        count += n
    return text, count


# --------------------------------------------------------------------------- tidy-ups (also deterministic)

_ISO = re.compile(r"(?<![\d-])(20\d{2})-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])(?![\d-])")
_MONTHS_EN = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
              "November", "December"]
_MONTHS_HI = ["जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त", "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"]


def human_dates(text: str, hindi: bool = False) -> str:
    """2027-01-04 → 4 January 2027 (or 4 जनवरी 2027): people read dates, tools speak ISO."""
    months = _MONTHS_HI if hindi else _MONTHS_EN
    return _ISO.sub(lambda m: f"{int(m.group(3))} {months[int(m.group(2)) - 1]} {m.group(1)}", text or "")


# Short Hindi words that may rightly come before a word starting the same way ("ही हीरा").
_HINDI_SHORT_WORDS = {"न", "ना", "ही", "भी", "तो", "से", "के", "की", "का", "को", "ने", "में", "पर", "है", "हैं", "और",
                      "या", "जो", "वह", "यह", "कि", "हम", "तुम", "आप", "वे", "ये", "जब", "तब", "अब", "सब", "कब"}
_STUTTER = re.compile(r"(?<!\S)([\u0900-\u097F]{1,3})\s+(?=\1[\u0900-\u097F])")


def fix_stutter(text: str) -> str:
    """Drops a broken repeat like "शी शीतकालीन" (the lite model's Hindi slip), keeping real short words."""
    return _STUTTER.sub(lambda m: m.group(0) if m.group(1) in _HINDI_SHORT_WORDS else "", text or "")
