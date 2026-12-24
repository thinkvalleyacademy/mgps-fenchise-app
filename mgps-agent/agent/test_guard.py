"""Run: python test_guard.py"""
from guard import SCOPE_REPLY, grounded, redact


def test_made_up_answers_without_tools_are_replaced():
    assert grounded("The capital of France is Paris.", []) == (SCOPE_REPLY, True)
    assert grounded("Here's a joke: why did the chicken cross the road?", [])[1] is True  # a "?" alone is not a clarifying question
    assert grounded("Sure! Here is a poem about the sea.", [])[1] is True


def test_refusals_and_questions_back_are_kept():
    for text in ["I can only answer questions about the school.", "I cannot change attendance; use Attendance → Take register.",
                 "Which branch do you mean?", "Do you mean this week or next week?", "I don't have a tool for phone numbers."]:
        assert grounded(text, []) == (text, False), text


def test_answers_with_tools_are_left_alone():
    assert grounded("Nursery had 86.1%.", ["attendance_summary"]) == ("Nursery had 86.1%.", False)


def test_phones_emails_and_ids_are_removed():
    text, n = redact("Call 98765 43210 or +91-9876543210, write to a.parent@gmail.com; Aadhaar 1234 5678 9012.")
    assert n == 4
    assert "98765" not in text and "@" not in text and "9012" not in text


def test_money_dates_and_counts_survive():
    text = "₹1,56,599 is due; school reopens on 4 January 2027; 49 children; week 7; 2026-12-21."
    assert redact(text) == (text, 0)


def test_iso_dates_become_dates_people_read():
    from guard import human_dates
    assert human_dates("Reopens on 2027-01-04; break 2026-12-21 to 2027-01-02.") == "Reopens on 4 January 2027; break 21 December 2026 to 2 January 2027."
    assert human_dates("2027-01-04 को", hindi=True) == "4 जनवरी 2027 को"
    assert human_dates("₹1,56,599 and 2026-13-40 stay") == "₹1,56,599 and 2026-13-40 stay"


def test_hindi_stutter_is_removed_but_short_words_stay():
    from guard import fix_stutter
    assert fix_stutter("शी शीतकालीन अवकाश सूचना") == "शीतकालीन अवकाश सूचना"
    assert fix_stutter("वह ही हीरा है") == "वह ही हीरा है"
    assert fix_stutter("न नया, न पुराना") == "न नया, न पुराना"


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
            print("ok", name)
