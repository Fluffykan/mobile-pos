package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contract: POS-STAT-001/002/003/004, POS-HIST-006, POS-SALE-006. */
class SalesStatisticsTest {
    @TempDir Path directory;

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneId.systemDefault());
    }

    private static SaleLine line(String barcode, String name, String price, int quantity) {
        return new SaleLine(barcode, name, new BigDecimal(price), quantity);
    }

    @Test // POS-STAT-001, POS-STAT-003, POS-STAT-004
    void noCompletedSalesProducesZeroStatistics() {
        PosRepository repo = new PosRepository(directory.resolve("empty.db"));
        SalesStatistics stats = new SalesStatistics(repo, at("2026-01-05T12:00:00Z"));
        assertEquals(0, stats.overall().transactionCount());
        assertEquals(new BigDecimal("0.00"), stats.overall().subtotal());
        assertEquals(new BigDecimal("0.00"), stats.overall().gst());
        assertEquals(new BigDecimal("0.00"), stats.overall().total());
        assertTrue(stats.quantityRanking().isEmpty());
        assertTrue(stats.revenueRanking().isEmpty());
        assertEquals(0, stats.summary().totals().transactionCount());
    }

    @Test // POS-STAT-001/002/003/004, POS-HIST-006, POS-SALE-006
    void savedSalesDriveTotalsRankingsInclusiveRangesAndSummary() {
        Path db = directory.resolve("statistics.db");
        PosRepository firstDay = new PosRepository(db, at("2026-01-01T10:00:00Z"));
        firstDay.saveActive(List.of(line("STASH", "Unfinished", "50.00", 1)));
        firstDay.stashActive();
        firstDay.saveActive(List.of(line("CANCEL", "Cancelled", "60.00", 1)));
        firstDay.cancelActive();

        CompletedSale first = firstDay.complete(List.of(
                line("A", "First A", "2.00", 2),
                line("B", "B", "1.00", 1)));
        PosRepository middleDay = new PosRepository(db, at("2026-01-02T10:00:00Z"));
        CompletedSale deleted = middleDay.complete(List.of(line("DELETE", "Mistake", "100.00", 1)));
        middleDay.deleteSale(deleted.id());
        PosRepository lastDay = new PosRepository(db, at("2026-01-03T10:00:00Z"));
        CompletedSale last = lastDay.complete(List.of(
                line("A", "Changed A", "3.00", 1),
                line("C", "C", "1.00", 1)));

        SalesStatistics stats = new SalesStatistics(lastDay, at("2026-01-04T12:00:00Z"));
        StatsSnapshot overall = stats.overall();
        assertEquals(2, overall.transactionCount());
        assertEquals(new BigDecimal("9.00"), overall.subtotal());
        assertEquals(new BigDecimal("0.81"), overall.gst());
        assertEquals(new BigDecimal("9.81"), overall.total());
        assertEquals(List.of("A", "B", "C"), stats.quantityRanking().stream().map(ItemRanking::barcode).toList());
        assertEquals(List.of(3, 1, 1), stats.quantityRanking().stream().map(ItemRanking::quantity).toList());
        assertEquals(List.of("A", "B", "C"), stats.revenueRanking().stream().map(ItemRanking::barcode).toList());
        assertEquals(List.of(new BigDecimal("7.00"), new BigDecimal("1.00"), new BigDecimal("1.00")),
                stats.revenueRanking().stream().map(ItemRanking::revenue).toList());

        LocalDate jan1 = first.completedAt().toLocalDate();
        LocalDate jan3 = last.completedAt().toLocalDate();
        RangeStatistics allDays = stats.forRange(jan1, jan3);
        assertEquals(2, allDays.totals().transactionCount());
        assertEquals(new BigDecimal("9.81"), allDays.totals().total());
        assertEquals(3, allDays.days());
        assertEquals(new BigDecimal("3.27"), allDays.averagePerDay());
        assertEquals(new BigDecimal("5.45"), stats.forRange(jan1, jan1).totals().total());
        assertEquals(new BigDecimal("4.36"), stats.forRange(jan3, jan3).totals().total());
        assertEquals(0, stats.forRange(jan1.plusDays(1), jan1.plusDays(1)).totals().transactionCount());
        assertEquals(new BigDecimal("0.00"), stats.forRange(jan1.plusDays(1), jan1.plusDays(1)).averagePerDay());
        assertThrows(IllegalArgumentException.class, () -> stats.forRange(jan3, jan1));

        SalesSummary summary = stats.summary();
        assertEquals(LocalDateTime.ofInstant(at("2026-01-04T12:00:00Z").instant(), ZoneId.systemDefault()),
                summary.generatedAt());
        assertEquals(overall, summary.totals());
        assertEquals(List.of("A", "B", "C"), summary.items().stream().map(ItemRanking::barcode).toList());
        SalesSummary selected = stats.summary(jan3, jan3);
        assertEquals(jan3, selected.from());
        assertEquals(jan3, selected.to());
        assertEquals(new BigDecimal("4.36"), selected.totals().total());
        assertEquals(List.of("A", "C"), selected.items().stream().map(ItemRanking::barcode).sorted().toList());
        assertEquals(0, stats.summary(jan1.plusDays(1), jan1.plusDays(1)).totals().transactionCount());
        assertEquals(1, stats.summary(null, jan1).totals().transactionCount());
        assertEquals(1, stats.summary(jan3, null).totals().transactionCount());
        assertThrows(IllegalArgumentException.class, () -> stats.summary(jan3, jan1));
    }
}
