"""Run: python -m pytest mgps-agent/agent/test_shield.py (or python test_shield.py)."""
from shield import Shield


def test_tool_result_names_are_swapped_everywhere():
    s = Shield()
    result = {"structuredContent": {"lowest": [{"child": "Aarav Sharma", "class": "Nursery"}]},
              "content": [{"type": "text", "text": '{"lowest":[{"child":"Aarav Sharma","class":"Nursery"}]}'}]}
    hidden = s.hide(result)
    assert "Aarav" not in str(hidden)
    assert hidden["structuredContent"]["lowest"][0]["child"] == "[Child 1]"
    assert hidden["structuredContent"]["lowest"][0]["class"] == "Nursery"


def test_question_names_from_backend_keep_their_placeholder():
    s = Shield({"Aarav Sharma": "[Child 1]"})
    hidden = s.hide({"child": "aarav sharma"})
    assert hidden == {"child": "[Child 1]"}
    assert s.placeholder("Diya Rao") == "[Child 2]"


def test_reveal_puts_names_back_and_leaves_unknown_ones():
    s = Shield()
    s.hide([{"child": "Aarav Sharma"}, {"child": "Diya Rao"}])
    assert s.reveal("[Child 2] and Child 1 were absent; [Child 9] is unknown.") == \
        "Diya Rao and Aarav Sharma were absent; [Child 9] is unknown."


def test_longer_names_first_and_whole_words_only():
    s = Shield({"Ram": "[Child 1]", "Ram Kumar": "[Child 2]"})
    assert s.hide_text("Ram Kumar and Ram, not Ramesh") == "[Child 2] and [Child 1], not Ramesh"


def test_branch_names_and_numbers_are_left_alone():
    s = Shield()
    assert s.hide({"name": "Sonbhadra", "count": 3}) == {"name": "Sonbhadra", "count": 3}


def test_adults_from_the_question_share_the_numbering():
    s = Shield({"Sunita Devi": "[Person 1]", "Aarav": "[Child 2]"})
    assert s.placeholder("Diya Rao") == "[Child 3]"
    assert s.reveal("[Person 1] is the parent of [Child 2].") == "Sunita Devi is the parent of Aarav."


if __name__ == "__main__":
    for name, fn in list(globals().items()):
        if name.startswith("test_"):
            fn()
            print("ok", name)
