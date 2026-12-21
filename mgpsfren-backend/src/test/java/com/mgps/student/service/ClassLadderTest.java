package com.mgps.student.service;

import com.mgps.academic.entity.AcademicClass;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ClassLadderTest {

    private static final LocalDate SESSION = LocalDate.of(2026, 4, 1);

    private static AcademicClass cls(String name) {
        AcademicClass c = new AcademicClass();
        c.setName(name);
        return c;
    }

    @Test
    void childOfRightAgeFitsTheClass() {
        assertThat(ClassLadder.eligibilityProblem(cls("Nursery"), LocalDate.of(2023, 1, 10), SESSION)).isNull(); // 3y 2m
        assertThat(ClassLadder.eligibilityProblem(cls("LKG"), LocalDate.of(2022, 4, 1), SESSION)).isNull();     // 4y exactly
        assertThat(ClassLadder.eligibilityProblem(cls("Class 1"), LocalDate.of(2020, 3, 1), SESSION)).isNull(); // 6y 1m
    }

    @Test
    void tooYoungOrTooOldIsExplained() {
        String p = ClassLadder.eligibilityProblem(cls("UKG"), LocalDate.of(2023, 6, 1), SESSION);
        assertThat(p).isEqualTo("Age 2y 10m on 1 Apr 2026 does not suit UKG (4½ to 6½ years)");
        assertThat(ClassLadder.eligibilityProblem(cls("Playgroup"), LocalDate.of(2021, 1, 1), SESSION)).contains("5y 3m");
    }

    @Test
    void unknownClassesAndMissingBirthdaysAreNotChecked() {
        assertThat(ClassLadder.eligibilityProblem(cls("Day care"), LocalDate.of(2025, 1, 1), SESSION)).isNull();
        assertThat(ClassLadder.eligibilityProblem(cls("LKG"), null, SESSION)).isNull();
    }
}
