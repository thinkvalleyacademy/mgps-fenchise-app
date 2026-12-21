package com.mgps.fee.ledger;

import jakarta.persistence.*;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

/** The office's count at the end of a day, against what the receipts say. */
@Entity
@Table(name = "fee_daybook_closings")
@IdClass(FeeDaybookClosing.Key.class)
public class FeeDaybookClosing {
    @Id @Column(name = "school_id") private UUID schoolId;
    @Id private LocalDate day;
    @Column(name = "cash_expected", nullable = false, precision = 12, scale = 2) private BigDecimal cashExpected;
    @Column(name = "cash_counted", nullable = false, precision = 12, scale = 2) private BigDecimal cashCounted;
    @Column(name = "upi_expected", nullable = false, precision = 12, scale = 2) private BigDecimal upiExpected;
    @Column(name = "other_expected", nullable = false, precision = 12, scale = 2) private BigDecimal otherExpected;
    @Column(name = "upi_matched", nullable = false) private boolean upiMatched;
    @Column(length = 500) private String note;
    @Column(name = "closed_by") private UUID closedBy;
    @Column(name = "closed_by_name", length = 160) private String closedByName;
    @Column(name = "closed_at", nullable = false) private LocalDateTime closedAt;

    protected FeeDaybookClosing() {
    }

    public FeeDaybookClosing(UUID schoolId, LocalDate day) {
        this.schoolId = schoolId;
        this.day = day;
    }

    void close(BigDecimal cashExpected, BigDecimal cashCounted, BigDecimal upiExpected, BigDecimal otherExpected,
               boolean upiMatched, String note, UUID by, String byName) {
        this.cashExpected = cashExpected;
        this.cashCounted = cashCounted;
        this.upiExpected = upiExpected;
        this.otherExpected = otherExpected;
        this.upiMatched = upiMatched;
        this.note = note;
        this.closedBy = by;
        this.closedByName = byName;
        this.closedAt = LocalDateTime.now();
    }

    public LocalDate getDay() { return day; }
    public BigDecimal getCashExpected() { return cashExpected; }
    public BigDecimal getCashCounted() { return cashCounted; }
    public BigDecimal getUpiExpected() { return upiExpected; }
    public boolean isUpiMatched() { return upiMatched; }
    public String getNote() { return note; }
    public String getClosedByName() { return closedByName; }
    public LocalDateTime getClosedAt() { return closedAt; }

    public static class Key implements Serializable {
        private UUID schoolId;
        private LocalDate day;

        public Key() {
        }

        public Key(UUID schoolId, LocalDate day) {
            this.schoolId = schoolId;
            this.day = day;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(schoolId, k.schoolId) && Objects.equals(day, k.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(schoolId, day);
        }
    }
}
