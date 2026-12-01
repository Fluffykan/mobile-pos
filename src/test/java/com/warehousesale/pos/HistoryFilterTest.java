package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryFilterTest {
    private static CompletedSale sale(String id, String completedAt) {
        return new CompletedSale(id, LocalDateTime.parse(completedAt), List.of(),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "Cash", "R" + id.substring(0, 10));
    }

    @Test
    void matchesReceiptNumberAndIncludesBothDateBoundaries() {
        CompletedSale before = sale("1111111111-0000", "2026-11-30T23:59:59");
        CompletedSale first = sale("1234567890-0000", "2026-12-01T00:00:00");
        CompletedSale last = sale("1234567891-0000", "2026-12-02T23:59:59");
        CompletedSale after = sale("9876543210-0000", "2026-12-03T00:00:00");
        List<CompletedSale> sales = List.of(before, first, last, after);

        assertEquals(List.of(first, last), HistoryFilter.apply(sales, "R123456789", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2)));
        assertEquals(List.of(before, first), HistoryFilter.apply(sales, "", null, LocalDate.of(2026, 12, 1)));
        assertEquals(List.of(last, after), HistoryFilter.apply(sales, "", LocalDate.of(2026, 12, 2), null));
        assertThrows(IllegalArgumentException.class,
                () -> HistoryFilter.apply(sales, "", LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1)));
    }
}
