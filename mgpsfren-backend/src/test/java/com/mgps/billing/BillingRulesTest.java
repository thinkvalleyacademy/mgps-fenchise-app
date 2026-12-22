package com.mgps.billing;

import com.mgps.billing.BillingRules.Cycle;
import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class BillingRulesTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }

    @Test
    void cycleAmountsAndPeriods() {
        assertEquals(d("14997.00"), BillingRules.amountFor(d("4999"), Cycle.QUARTERLY));
        assertEquals(d("59988.00"), BillingRules.amountFor(d("4999"), Cycle.YEARLY));
        assertEquals(LocalDate.of(2027, 1, 31), BillingRules.periodEnd(LocalDate.of(2027, 1, 1), Cycle.MONTHLY));
        assertEquals(LocalDate.of(2027, 3, 31), BillingRules.periodEnd(LocalDate.of(2027, 1, 1), Cycle.QUARTERLY));
        assertEquals(LocalDate.of(2027, 2, 14), BillingRules.periodEnd(LocalDate.of(2027, 1, 15), Cycle.MONTHLY));
        assertEquals(Cycle.MONTHLY, Cycle.of(null));
        assertEquals(Cycle.HALF_YEARLY, Cycle.of("half_yearly"));
        assertThrows(BusinessLogicException.class, () -> Cycle.of("weekly"));
    }

    @Test
    void gstSplitsWithinAndAcrossStates() {
        BillingRules.Tax in = BillingRules.tax(d("4999"), d("18"), true);
        assertEquals(d("449.91"), in.cgst());
        assertEquals(d("449.91"), in.sgst());
        assertEquals(d("0.00"), in.igst());
        assertEquals(d("5898.82"), in.total());
        BillingRules.Tax out = BillingRules.tax(d("4999"), d("18"), false);
        assertEquals(d("899.82"), out.igst());
        assertEquals(d("5898.82"), out.total());
        BillingRules.Tax odd = BillingRules.tax(d("100.05"), d("18"), true);
        assertEquals(odd.total(), odd.taxable().add(odd.cgst()).add(odd.sgst()));
        assertTrue(BillingRules.intraState("09ABCDE1234F1Z5", null, "09", "Uttar Pradesh"));
        assertFalse(BillingRules.intraState("10ABCDE1234F1Z5", "Uttar Pradesh", "09", "Uttar Pradesh"));
        assertTrue(BillingRules.intraState(null, " uttar pradesh ", "09", "Uttar Pradesh"));
        assertFalse(BillingRules.intraState(null, "Bihar", "09", "Uttar Pradesh"));
        assertThrows(BusinessLogicException.class, () -> BillingRules.gstRate(d("30")));
    }

    @Test
    void invoiceNumbersAndDueDates() {
        assertEquals("2026-27", BillingRules.financialYear(LocalDate.of(2026, 12, 22)));
        assertEquals("2026-27", BillingRules.financialYear(LocalDate.of(2027, 3, 31)));
        assertEquals("2027-28", BillingRules.financialYear(LocalDate.of(2027, 4, 1)));
        assertEquals("MGPS/2026-27/0007", BillingRules.invoiceNumber(LocalDate.of(2026, 12, 22), 7));
        assertEquals(LocalDate.of(2027, 1, 1), BillingRules.dueOn(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 1)));
        assertEquals(LocalDate.of(2027, 1, 17), BillingRules.dueOn(LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 1)));
    }

    @Test
    void paymentsNeedATransactionNumber() {
        assertEquals("UTR123456789", BillingRules.reference("upi", " utr 123456789 "));
        assertEquals("000123", BillingRules.reference("CHEQUE", "000123"));
        assertNull(BillingRules.reference("CASH", ""));
        assertThrows(BusinessLogicException.class, () -> BillingRules.reference("UPI", "12"));
        assertThrows(BusinessLogicException.class, () -> BillingRules.reference("BANK", "abc$%^123"));
        assertThrows(BusinessLogicException.class, () -> BillingRules.reference("CARD", "123456"));
        assertEquals(d("100.00"), BillingRules.paymentAmount(d("100"), d("5898.82")));
        assertThrows(BusinessLogicException.class, () -> BillingRules.paymentAmount(d("6000"), d("5898.82")));
        assertThrows(BusinessLogicException.class, () -> BillingRules.paymentAmount(d("0"), d("10")));
        LocalDate t = LocalDate.of(2026, 12, 22);
        assertEquals(t, BillingRules.paidOn(null, t));
        assertThrows(BusinessLogicException.class, () -> BillingRules.paidOn(t.plusDays(1), t));
    }

    @Test
    void remindersStepUpWithLateness() {
        LocalDate due = LocalDate.of(2027, 1, 1);
        assertEquals(0, BillingRules.reminderStage(due, due.minusDays(5)));
        assertEquals(1, BillingRules.reminderStage(due, due.minusDays(3)));
        assertEquals(2, BillingRules.reminderStage(due, due));
        assertEquals(2, BillingRules.reminderStage(due, due.plusDays(6)));
        assertEquals(3, BillingRules.reminderStage(due, due.plusDays(7)));
        assertEquals(4, BillingRules.reminderStage(due, due.plusDays(14)));
        assertEquals(5, BillingRules.reminderStage(due, due.plusDays(45)));
        assertTrue(BillingRules.reminderText(5, "MGPS/2026-27/0001", d("10.00"), due).contains("on hold"));
        assertEquals(0, BillingRules.trialDays(null));
        assertThrows(BusinessLogicException.class, () -> BillingRules.trialDays(91));
    }
}
