package com.mgps.dailylife;

import com.mgps.access.AccessScopeService.Scope;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.dailylife.DailyDtos.ApprovedPerson;
import com.mgps.dailylife.DailyDtos.DiaryInput;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DailyLifeRulesTest {

    private final UUID lkg = UUID.randomUUID();
    private final UUID ukg = UUID.randomUUID();

    private Scope teacher() {
        return new Scope(false, UserRole.TEACHER, Set.of(UserRole.TEACHER), Set.of(lkg), Set.of());
    }

    private Scope parent() {
        return new Scope(false, UserRole.PARENT, Set.of(UserRole.PARENT), Set.of(lkg), Set.of(UUID.randomUUID()));
    }

    private Scope wide(UserRole role) {
        return new Scope(true, role, Set.of(role), Set.of(), Set.of());
    }

    @Test
    void pickupLineReadsNameRelationAndMasksPhone() {
        ApprovedPerson p = PickupList.parseLine("Sita Devi (Grandmother) 98765 00000");
        assertThat(p.name()).isEqualTo("Sita Devi");
        assertThat(p.relation()).isEqualTo("Grandmother");
        assertThat(p.phone()).isNotNull().doesNotContain("98765");
        assertThat(PickupList.parseLine("Ramu driver")).extracting(ApprovedPerson::name).isEqualTo("Ramu driver");
        assertThat(PickupList.parseLine("   ")).isNull();
    }

    @Test
    void approvedListMergesWithoutDuplicates() {
        List<ApprovedPerson> list = PickupList.merge(
            List.of(new ApprovedPerson("Rajesh Sharma", "Father", null, "PARENT")),
            new ApprovedPerson("Priya Sharma", "Mother", null, "GUARDIAN"),
            "Mr. Rajesh Sharma\nSita Devi (Grandmother) 98765 00000\n\n");
        assertThat(list).extracting(ApprovedPerson::name).containsExactly("Rajesh Sharma", "Priya Sharma", "Sita Devi");
        List<ApprovedPerson> filled = PickupList.merge(List.of(new ApprovedPerson("Rajesh Sharma", "Father", null, "PARENT"),
            new ApprovedPerson("rajesh sharma", "Parent", "98xxxxx210", "PARENT")), null, null);
        assertThat(filled).singleElement().satisfies(p -> {
            assertThat(p.relation()).isEqualTo("Father");
            assertThat(p.phone()).isEqualTo("98xxxxx210");
        });
    }

    @Test
    void namesMatchIgnoringCaseSpacingAndTitles() {
        List<ApprovedPerson> list = List.of(new ApprovedPerson("Sita Devi", null, null, "LIST"));
        assertThat(PickupList.isApproved(list, "  smt. SITA   devi ")).isTrue();
        assertThat(PickupList.isApproved(list, "Sita")).isFalse();
        assertThat(PickupList.isApproved(list, "")).isFalse();
    }

    @Test
    void onlyAssignedTeachersAndLeadsWrite() {
        assertThat(DailyLifeService.canWrite(teacher(), true)).isTrue();
        assertThat(DailyLifeService.canWrite(teacher(), false)).isFalse();
        assertThat(DailyLifeService.canWrite(wide(UserRole.SCHOOL_ADMIN), false)).isTrue();
        assertThat(DailyLifeService.canWrite(wide(UserRole.PRINCIPAL), false)).isTrue();
        assertThat(DailyLifeService.canWrite(wide(UserRole.ACCOUNTANT), false)).isFalse();
        assertThat(DailyLifeService.canWrite(wide(UserRole.STAFF), false)).isFalse();
        assertThat(DailyLifeService.canWrite(parent(), true)).isFalse();
    }

    @Test
    void parentsDoNotReadClassSheets() {
        assertThat(DailyLifeService.canReadClassAsSchool(parent(), lkg)).isFalse();
        assertThat(DailyLifeService.canReadClassAsSchool(teacher(), lkg)).isTrue();
        assertThat(DailyLifeService.canReadClassAsSchool(teacher(), ukg)).isFalse();
        assertThat(DailyLifeService.canReadClassAsSchool(wide(UserRole.STAFF), ukg)).isTrue();
        assertThat(DailyLifeService.canReadClassAsSchool(wide(UserRole.HO_READONLY), ukg)).isFalse();
    }

    @Test
    void gateIsForSchoolStaff() {
        assertThat(DailyLifeService.canWorkGate(wide(UserRole.STAFF))).isTrue();
        assertThat(DailyLifeService.canWorkGate(teacher())).isTrue();
        assertThat(DailyLifeService.canWorkGate(parent())).isFalse();
        assertThat(DailyLifeService.canWorkGate(wide(UserRole.ACCOUNTANT))).isFalse();
    }

    @Test
    void diaryInputIsNormalisedAndChecked() {
        UUID kid = UUID.randomUUID();
        DiaryInput in = DailyLifeService.clean(new DiaryInput(kid, "happy", "all", " ", null, LocalTime.of(12, 30), LocalTime.of(13, 15),
            null, new BigDecimal("37.2"), null, null, "  Painted a sun  "));
        assertThat(in.mood()).isEqualTo("HAPPY");
        assertThat(in.breakfast()).isEqualTo("ALL");
        assertThat(in.lunch()).isNull();
        assertThat(in.teacherNote()).isEqualTo("Painted a sun");
        assertThatThrownBy(() -> DailyLifeService.clean(new DiaryInput(kid, "grumpy", null, null, null, null, null, null, null, null, null, null)))
            .isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> DailyLifeService.clean(new DiaryInput(kid, null, null, null, null, null, null, null, new BigDecimal("99"), null, null, null)))
            .isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> DailyLifeService.clean(new DiaryInput(kid, null, null, null, null, LocalTime.of(14, 0), LocalTime.of(13, 0), null, null, null, null, null)))
            .isInstanceOf(BusinessLogicException.class);
    }
}
