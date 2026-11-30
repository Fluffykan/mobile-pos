package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Contract: POS-SALE-003, POS-SALE-004. */
class SaleTotalsTest {
    @Test // POS-SALE-004
    void emptySaleHasZeroMoney() {
        SaleTotals totals = SaleTotals.from(List.of());
        assertEquals(new BigDecimal("0.00"), totals.subtotal());
        assertEquals(new BigDecimal("0.00"), totals.gst());
        assertEquals(new BigDecimal("0.00"), totals.total());
    }

    @Test // POS-SALE-003, POS-SALE-004
    void lineTotalsUseDecimalArithmeticAndGstRoundsOnceOnWholeSubtotal() {
        SaleLine first = new SaleLine("0001", "Small one", new BigDecimal("0.03"), 1);
        SaleLine second = new SaleLine("A2", "Small two", new BigDecimal("0.03"), 1);
        SaleLine third = new SaleLine("B3", "Other", new BigDecimal("0.10"), 3);

        assertEquals(new BigDecimal("0.03"), first.lineTotal());
        assertEquals(new BigDecimal("0.30"), third.lineTotal());
        SaleTotals totals = SaleTotals.from(List.of(first, second, third));
        assertEquals(new BigDecimal("0.36"), totals.subtotal());
        assertEquals(new BigDecimal("0.03"), totals.gst());
        assertEquals(new BigDecimal("0.39"), totals.total());

        SaleTotals roundingBoundary = SaleTotals.from(List.of(first, second));
        assertEquals(new BigDecimal("0.06"), roundingBoundary.subtotal());
        assertEquals(new BigDecimal("0.01"), roundingBoundary.gst(),
                "GST must be rounded once for the sale, not once per line");
        assertEquals(new BigDecimal("0.07"), roundingBoundary.total());
    }

    @Test // POS-SALE-003
    void quantityMustBePositive() {
        assertThrows(IllegalArgumentException.class,
                () -> new SaleLine("X", "Item", new BigDecimal("1.00"), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new SaleLine("X", "Item", new BigDecimal("1.00"), -2));
    }
}
