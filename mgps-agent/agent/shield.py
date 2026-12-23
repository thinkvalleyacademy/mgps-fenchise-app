"""Name swapping: no child's or person's name reaches the model.

The backend swaps names it finds in the question before the question gets here and sends the
pairs it used (name -> placeholder). Tool results are swapped here, after each tool call and
before the model sees them, with the same placeholders. The answer gets the real names back.
"""
from __future__ import annotations

import re
from typing import Any

# Keys whose values are a person's name in the MCP tool results.
NAME_KEYS = {"child", "studentName", "parentName", "teacher", "staffName"}
# "[Child 3]" for children, "[Person 4]" for adults the backend found in the question; one numbering.
PLACEHOLDER = re.compile(r"\[?(?:Child|Person) (\d+)\]?")


class Shield:
    def __init__(self, known: dict[str, str] | None = None) -> None:
        self._to_placeholder: dict[str, str] = {}
        self._to_name: dict[str, str] = {}
        self._next = 1
        for name, placeholder in (known or {}).items():
            m = PLACEHOLDER.fullmatch(placeholder or "")
            if name and m:
                self._remember(name, placeholder, int(m.group(1)))

    def _remember(self, name: str, placeholder: str, number: int) -> None:
        self._to_placeholder.setdefault(name.casefold(), placeholder)
        self._to_name.setdefault(number, name)
        self._next = max(self._next, number + 1)

    @property
    def count(self) -> int:
        return len(self._to_name)

    def placeholder(self, name: str) -> str:
        key = name.casefold()
        if key not in self._to_placeholder:
            placeholder = f"[Child {self._next}]"
            self._remember(name, placeholder, self._next)
        return self._to_placeholder[key]

    def hide_text(self, text: str) -> str:
        if not text or not self._to_placeholder:
            return text
        # Longest first, so "Aarav Sharma" goes before a lone "Aarav".
        for key in sorted(self._to_placeholder, key=len, reverse=True):
            text = re.sub(r"(?<!\w)" + re.escape(key) + r"(?!\w)", self._to_placeholder[key], text, flags=re.IGNORECASE)
        return text

    def hide(self, value: Any) -> Any:
        """Swaps names in a tool result: values under name keys, then any text that repeats them."""
        self._collect(value)
        return self._replace(value)

    def _collect(self, value: Any) -> None:
        if isinstance(value, dict):
            for k, v in value.items():
                if k in NAME_KEYS and isinstance(v, str) and v.strip():
                    self.placeholder(v.strip())
                else:
                    self._collect(v)
        elif isinstance(value, list):
            for v in value:
                self._collect(v)

    def _replace(self, value: Any) -> Any:
        if isinstance(value, dict):
            return {k: self._replace(v) for k, v in value.items()}
        if isinstance(value, list):
            return [self._replace(v) for v in value]
        if isinstance(value, str):
            return self.hide_text(value)
        return value

    def reveal(self, text: str) -> str:
        """Puts the real names back into the model's answer."""
        def back(m: re.Match[str]) -> str:
            return self._to_name.get(int(m.group(1)), m.group(0))
        return PLACEHOLDER.sub(back, text or "")
