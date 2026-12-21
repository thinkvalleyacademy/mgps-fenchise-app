package com.mgps.fee.ledger;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** The next receipt number for a school in one financial year. Incremented in the database. */
@Entity
@Table(name = "fee_receipt_series")
@IdClass(FeeReceiptSeries.Key.class)
public class FeeReceiptSeries {
    @Id @Column(name = "school_id") private UUID schoolId;
    @Id @Column(length = 20) private String series;
    @Column(name = "next_value", nullable = false) private int nextValue = 1;

    protected FeeReceiptSeries() {
    }

    public static class Key implements Serializable {
        private UUID schoolId;
        private String series;

        public Key() {
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(schoolId, k.schoolId) && Objects.equals(series, k.series);
        }

        @Override
        public int hashCode() {
            return Objects.hash(schoolId, series);
        }
    }
}
