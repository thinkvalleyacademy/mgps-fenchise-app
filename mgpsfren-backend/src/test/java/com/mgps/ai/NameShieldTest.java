package com.mgps.ai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class NameShieldTest {

    private static List<NameShield.Name> roster() {
        List<NameShield.Name> names = new ArrayList<>(NameShield.forChild("Aarav", "Sharma"));
        names.addAll(NameShield.forChild("Ram", "Kumar"));
        names.add(new NameShield.Name("Sunita Devi", false));
        return names;
    }

    @Test
    void fullNamesFirstNamesAndParentsAreSwapped() {
        var r = NameShield.shield("Was aarav sharma absent? And Ram? Call Sunita Devi.", roster());
        assertEquals("Was [Child 1] absent? And [Child 3]? Call [Person 2].", r.text());
        assertEquals(Map.of("Aarav Sharma", "[Child 1]", "Ram", "[Child 3]", "Sunita Devi", "[Person 2]"), r.pairs());
    }

    @Test
    void wholeWordsOnly() {
        var r = NameShield.shield("Ramesh asked about the program", roster());
        assertEquals("Ramesh asked about the program", r.text());
        assertTrue(r.pairs().isEmpty());
    }

    @Test
    void sameNameTwiceGetsOnePlaceholder() {
        var r = NameShield.shield("Aarav was late; was Aarav absent too?", roster());
        assertEquals("[Child 1] was late; was [Child 1] absent too?", r.text());
    }

    @Test
    void namesUnderThreeLettersAreLeftSoWordsSurvive() {
        var r = NameShield.shield("Is it on?", List.of(new NameShield.Name("It", true)));
        assertEquals("Is it on?", r.text());
    }

    @Test
    void questionsWithoutNamesPassUnchanged() {
        var r = NameShield.shield("Which class had the lowest attendance last month?", roster());
        assertEquals("Which class had the lowest attendance last month?", r.text());
        assertTrue(r.pairs().isEmpty());
    }
}
