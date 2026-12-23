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
