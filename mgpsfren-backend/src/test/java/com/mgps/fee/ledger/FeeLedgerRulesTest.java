package com.mgps.fee.ledger;

import com.mgps.access.ParentStudentLink;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.fee.service.FeeService;
import com.mgps.student.entity.Student;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FeeLedgerRulesTest {

    private static BigDecimal r(int v) { return BigDecimal.valueOf(v); }

    private final UUID tuition = UUID.randomUUID(), admission = UUID.randomUUID(), transport = UUID.randomUUID();

    private List<Allocation.Line> lines() {
        return List.of(
            new Allocation.Line(tuition, LocalDate.of(2026, 4, 1), "Tuition", r(3000), r(9000)),
            new Allocation.Line(admission, LocalDate.of(2026, 3, 15), "Admission", r(5000), r(0)),
            new Allocation.Line(transport, LocalDate.of(2026, 4, 1), "Transport", r(0), r(6000)));
    }

    private Map<UUID, BigDecimal> split(int amount) {
        return Allocation.split(lines(), r(amount)).stream().collect(Collectors.toMap(Allocation.Share::lineId, Allocation.Share::amount));
    }

    @Test
    void partPaymentSettlesOldestDueFirst() {
        Map<UUID, BigDecimal> s = split(6000);
        assertThat(s.get(admission)).isEqualByComparingTo("5000");
        assertThat(s.get(tuition)).isEqualByComparingTo("1000");
        assertThat(s).doesNotContainKey(transport);
    }

    @Test
    void extraPaysAheadAfterEverythingDue() {
        Map<UUID, BigDecimal> s = split(10000);
        assertThat(s.get(admission)).isEqualByComparingTo("5000");
        assertThat(s.get(tuition)).isEqualByComparingTo("3000");
        // Same due date: ahead money goes in name order, so Transport before Tuition.
        assertThat(s.get(transport)).isEqualByComparingTo("2000");
        assertThat(Allocation.maxPayable(lines())).isEqualByComparingTo("23000");
    }

    @Test
    void moreThanTheSessionIsRefused() {
        assertThatThrownBy(() -> split(23001)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("23000");
        assertThatThrownBy(() -> split(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void receiptNumbersFollowTheFinancialYear() {
        assertThat(FeeService.financialYear(LocalDate.of(2026, 12, 21))).isEqualTo("2026-27");
        assertThat(FeeService.financialYear(LocalDate.of(2027, 3, 31))).isEqualTo("2026-27");
        assertThat(FeeService.financialYear(LocalDate.of(2027, 4, 1))).isEqualTo("2027-28");
        assertThat(FeeService.financialYear(LocalDate.of(2099, 6, 1))).isEqualTo("2099-00");
        assertThat(FeeService.receiptNumber("MGPS", "2026-27", 42)).isEqualTo("MGPS/2026-27/00042");
        assertThat(FeeService.receiptNumber(null, "2026-27", 1)).isEqualTo("RCPT/2026-27/00001");
    }

    @Test
    void upiReferenceIsCleanedAndChecked() {
        assertThat(FeeLedgerService.normaliseRef(" 4123 5678-9012 ")).isEqualTo("412356789012");
        assertThat(FeeLedgerService.normaliseRef("axisb12345678")).isEqualTo("AXISB12345678");
        assertThatThrownBy(() -> FeeLedgerService.normaliseRef("12345")).isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> FeeLedgerService.normaliseRef("4123'; drop")).isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> FeeLedgerService.normaliseRef(null)).isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void moneyAndModesAreChecked() {
        assertThat(FeeLedgerService.money(new BigDecimal("1500"))).isEqualByComparingTo("1500.00");
        assertThatThrownBy(() -> FeeLedgerService.money(new BigDecimal("-1"))).isInstanceOf(BusinessLogicException.class);
        assertThatThrownBy(() -> FeeLedgerService.money(new BigDecimal("10.555"))).isInstanceOf(BusinessLogicException.class);
        assertThat(FeeLedgerService.mode("upi")).isEqualTo("UPI");
        assertThatThrownBy(() -> FeeLedgerService.mode("BITCOIN")).isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void instalmentStatus() {
        LocalDate today = LocalDate.of(2026, 12, 21);
        assertThat(FeeLedgerService.status(r(1000), r(1000), LocalDate.of(2026, 4, 10), today, true)).isEqualTo("PAID");
        assertThat(FeeLedgerService.status(r(1000), r(400), LocalDate.of(2026, 12, 10), today, true)).isEqualTo("OVERDUE");
        assertThat(FeeLedgerService.status(r(1000), r(400), LocalDate.of(2026, 12, 25), today, true)).isEqualTo("PART");
        assertThat(FeeLedgerService.status(r(1000), r(0), LocalDate.of(2026, 12, 25), today, true)).isEqualTo("DUE");
        assertThat(FeeLedgerService.status(r(1000), r(0), LocalDate.of(2027, 1, 10), today, false)).isEqualTo("UPCOMING");
    }

    private Student kid(String adm, LocalDate admitted, String phone) {
        Student s = new Student();
        s.setId(UUID.randomUUID());
        s.setAdmissionNumber(adm);
        s.setAdmissionDate(admitted);
        s.setParentPhone(phone);
        return s;
    }

    @Test
    void siblingsAreFoundByParentLoginOrPhoneEldestFirst() {
        Student older = kid("A1", LocalDate.of(2024, 4, 1), "+91 98765 43210");
        Student younger = kid("A2", LocalDate.of(2026, 4, 1), null);
        Student cousin = kid("A3", LocalDate.of(2025, 4, 1), "098765 43210"); // same phone as older
        Student alone = kid("A4", LocalDate.of(2025, 4, 1), "9000000000");
        UUID dad = UUID.randomUUID();
        List<ParentStudentLink> links = List.of(new ParentStudentLink(UUID.randomUUID(), dad, younger.getId(), "FATHER"),
            new ParentStudentLink(UUID.randomUUID(), dad, older.getId(), "FATHER"));
        List<List<Student>> fams = FeeLedgerService.families(List.of(younger, alone, cousin, older), links);
        assertThat(fams).hasSize(1);
        assertThat(fams.get(0)).extracting(Student::getAdmissionNumber).containsExactly("A1", "A3", "A2");
    }

    @Test
    void lateFeeRuleReadsPlainly() {
        assertThat(FeeLedgerService.fineRule(null)).isNull();
    }
}
