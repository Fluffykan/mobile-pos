package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contract: POS-HIST-004, POS-STAT-004. */
class ReceiptFormatterTest {
    @TempDir Path directory;

    @Test // POS-HIST-004, POS-HIST-003
    void reprintedReceiptUsesSavedLinesAndTotals() {
        Path db = directory.resolve("receipts.db");
        PosRepository repo = new PosRepository(db,
                Clock.fixed(Instant.parse("2026-02-04T11:30:00Z"), ZoneId.systemDefault()));
        SaleLine sold = new SaleLine("0007A", "Item, deluxe", new BigDecimal("2.25"), 2);
        repo.saveActive(List.of(sold));
        CompletedSale completed = repo.complete(repo.loadActive());
        String firstPrint = ReceiptFormatter.receipt(completed);

        repo.saveActive(List.of(new SaleLine("0007A", "Renamed", new BigDecimal("99.00"), 1)));
        String reprint = ReceiptFormatter.receipt(new PosRepository(db).getSale(completed.id()).orElseThrow());
        assertEquals(firstPrint, reprint);
        assertTrue(completed.receiptNumber().matches("R-[0-9]{8}-[0-9]{8}"));
        assertTrue(reprint.contains(completed.receiptNumber() + "\n"
                + completed.completedAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))));
        assertTrue(reprint.contains("Item, deluxe"));
        assertTrue(reprint.contains("  2 x $2.25"));
        assertTrue(reprint.contains("Subtotal") && reprint.contains("$4.50"));
        assertTrue(reprint.contains("GST (9%)") && reprint.contains("$0.41"));
        assertTrue(reprint.contains("TOTAL") && reprint.contains("$4.91"));
        assertFalse(reprint.contains("WAREHOUSE SALE"));
        assertFalse(reprint.contains("Thank you for shopping"));
        for (String line : reprint.split("\\R")) assertTrue(line.length() <= 32, "Receipt line too wide: " + line);
        assertFalse(reprint.contains("Renamed"));
        assertFalse(reprint.contains("99.00"));
    }

    @Test
    void receiptWrapsLongProductNamesAndAlignsAmounts() {
        SaleLine line = new SaleLine("ABC", "Extra long product name for testing wrapping", new BigDecimal("12.00"), 2);
        CompletedSale sale = new CompletedSale("12345678-0000-0000-0000-000000000000",
                java.time.LocalDateTime.of(2026, 12, 1, 2, 55), List.of(line),
                new BigDecimal("24.00"), new BigDecimal("2.16"), new BigDecimal("26.16"));
        String receipt = ReceiptFormatter.receipt(sale);

        assertTrue(receipt.contains("Extra long product name for\ntesting wrapping\n"));
        assertTrue(receipt.contains("  2 x $12.00" + " ".repeat(14) + "$24.00"));
        assertTrue(receipt.contains("Subtotal" + " ".repeat(18) + "$24.00"));
        for (String printedLine : receipt.split("\\R")) assertTrue(printedLine.length() <= 32);
    }

    @Test // POS-STASH-002, POS-HIST-003
    void stashPreviewAndHistoryDetailsShareReceiptLayout() {
        SaleLine line = new SaleLine("ABC", "A long product name for the receipt view", new BigDecimal("2.25"), 2);
        LocalDateTime date = LocalDateTime.of(2026, 12, 1, 2, 55);
        String id = "12345678-0000-0000-0000-000000000000";
        SaleTotals totals = SaleTotals.from(List.of(line));
        StashRecord stash = new StashRecord(id, date, 1, totals.total());
        CompletedSale sale = new CompletedSale(id, date, List.of(line), totals.subtotal(), totals.gst(), totals.total());

        String preview = ReceiptFormatter.stashPreview(stash, List.of(line));
        String receipt = ReceiptFormatter.receipt(sale);
        assertTrue(receipt.contains("A long product name for the\nreceipt view\n"));
        assertTrue(preview.contains("A long product name for the\nreceipt view\n"));
        assertTrue(receipt.contains("Payment: Cash"));
        assertEquals("S#12345678   01/12/2026 02:55:00", preview.split("\\R")[1]);
        assertTrue(preview.contains("  2 x $2.25"));
        assertTrue(preview.contains("GST (9%)"));
        for (String row : preview.split("\\R")) assertTrue(row.length() <= 32);
    }

    @Test // POS-STAT-004
    void cumulativeReportContainsGenerationTimeSalesTotalsAndQuantities() {
        PosRepository repo = new PosRepository(directory.resolve("summary.db"),
                Clock.fixed(Instant.parse("2026-02-04T12:00:00Z"), ZoneId.systemDefault()));
        CompletedSale completed = repo.complete(List.of(new SaleLine("A", "Apple", new BigDecimal("1.00"), 2)));
        SalesStatistics stats = new SalesStatistics(repo,
                Clock.fixed(Instant.parse("2026-02-05T12:00:00Z"), ZoneId.systemDefault()));
        SalesSummary summary = stats.summary();
        String report = ReceiptFormatter.summary(summary);

        assertTrue(report.contains("SALES SUMMARY"));
        assertTrue(report.contains(summary.generatedAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))));
        assertTrue(report.contains("From: All dates"));
        assertTrue(report.contains("To:   All dates"));
        assertTrue(report.contains("Transactions") && report.contains("1"));
        assertTrue(report.contains("Subtotal") && report.contains("$2.00"));
        assertTrue(report.contains("GST (9%)") && report.contains("$0.18"));
        assertTrue(report.contains("TOTAL") && report.contains("$2.18"));
        assertTrue(report.contains("Apple") && report.contains("qty 2") && report.contains("$2.00"));
        for (String row : report.split("\\R")) assertTrue(row.length() <= 32, "Summary line too wide: " + row);
        java.time.LocalDate saleDate = completed.completedAt().toLocalDate();
        SalesSummary today = stats.summary(saleDate, saleDate);
        assertTrue(ReceiptFormatter.summary(today).contains("From: " + saleDate.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))));
    }
}
