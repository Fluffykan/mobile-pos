package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReceiptIdentitySettingsTest {
    @TempDir Path directory;

    private static SaleLine item() {
        return new SaleLine("00042A", "Widget", new BigDecimal("2.00"), 1, "SKU-1");
    }

    @Test
    void settingsPersistAndReceiptHeaderWrapsWithoutChangingBody() {
        Path db = directory.resolve("settings.db");
        PosRepository repo = new PosRepository(db);
        assertEquals("", repo.getSetting("company_name"));
        repo.saveSetting("company_name", "Example Warehouse Company With A Long Name");
        repo.saveSetting("gst_registration_number", "M2-1234567-8");
        PosRepository restarted = new PosRepository(db);
        assertEquals("Example Warehouse Company With A Long Name", restarted.getSetting("company_name"));
        assertEquals("M2-1234567-8", restarted.getSetting("gst_registration_number"));
        CompletedSale sale = restarted.complete(List.of(item()));
        String receipt = ReceiptFormatter.receipt(sale, restarted.getSetting("company_name"),
                restarted.getSetting("gst_registration_number"));
        assertTrue(receipt.startsWith("Example Warehouse Company With A\nLong Name\nM2-1234567-8\n"));
        assertTrue(receipt.contains(sale.receiptNumber()));
        assertTrue(receipt.contains("Widget"));
        for (String line : receipt.split("\\R")) assertTrue(line.length() <= 32);
        restarted.saveSetting("company_name", "");
        assertFalse(ReceiptFormatter.receipt(sale, "", "").contains("null"));
        assertThrows(IllegalArgumentException.class, () -> restarted.saveSetting("company_name", "bad\nline"));
    }

    @Test
    void receiptNumbersSurviveRestartAndAreNotReusedAfterDeletion() {
        Path db = directory.resolve("numbers.db");
        PosRepository repo = new PosRepository(db);
        CompletedSale first = repo.complete(List.of(item()));
        String day=first.completedAt().format(java.time.format.DateTimeFormatter.ofPattern("ddMMyyyy"));
        assertEquals("R-"+day+"-00000000", first.receiptNumber());
        assertEquals(first.receiptNumber(), new PosRepository(db).getSale(first.id()).orElseThrow().receiptNumber());
        repo.deleteSale(first.id());
        CompletedSale second = new PosRepository(db).complete(List.of(item()));
        assertEquals("R-"+day+"-00000001", second.receiptNumber());
    }

    @Test
    void dailyCounterResetsAtLocalMidnight() {
        Path db=directory.resolve("daily.db");
        ZoneId zone=ZoneId.of("Asia/Singapore");
        PosRepository dayOne=new PosRepository(db,Clock.fixed(Instant.parse("2026-12-01T15:59:59Z"),zone));
        assertEquals("R-01122026-00000000",dayOne.complete(List.of(item())).receiptNumber());
        assertEquals("R-01122026-00000001",dayOne.complete(List.of(item())).receiptNumber());
        PosRepository dayTwo=new PosRepository(db,Clock.fixed(Instant.parse("2026-12-01T16:00:00Z"),zone));
        CompletedSale next=dayTwo.complete(List.of(item()));
        assertEquals("R-02122026-00000000",next.receiptNumber());
        assertTrue(ReceiptFormatter.receipt(next).contains("R-02122026-00000000\n02/12/2026 00:00:00"));
    }

    @Test
    void legacySalesReceiveStableNumbersAndReportUsesBarcode() throws Exception {
        Path db = directory.resolve("legacy.db");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL)");
            statement.execute("INSERT INTO sales VALUES('old','2026-12-01T10:00:00','1.00','0.09','1.09')");
            statement.execute("INSERT INTO sales VALUES('later','2026-12-01T11:00:00','1.00','0.09','1.09')");
        }
        PosRepository repo = new PosRepository(db);
        assertEquals("R-01122026-00000000", repo.getSale("old").orElseThrow().receiptNumber());
        assertEquals("R-01122026-00000000", new PosRepository(db).getSale("old").orElseThrow().receiptNumber());
        assertEquals("R-01122026-00000001", repo.getSale("later").orElseThrow().receiptNumber());
        CompletedSale changed = new CompletedSale("two", LocalDateTime.of(2026,12,1,11,0),
                List.of(new SaleLine("00042A", "Renamed", new BigDecimal("3.00"), 2, "SKU-2")),
                new BigDecimal("6.00"), new BigDecimal("0.54"), new BigDecimal("6.54"), "Cash", "R-01122026-00000001");
        CompletedSale original = new CompletedSale("one", LocalDateTime.of(2026,12,1,10,0),
                List.of(item()), new BigDecimal("2.00"), new BigDecimal("0.18"), new BigDecimal("2.18"), "Cash", "R-01122026-00000000");
        String report = SalesReportCsv.format(new SalesSummary(LocalDateTime.of(2026,12,2,0,0),null,null,null,List.of()),
                List.of(original, changed));
        List<List<String>> rows = CsvCatalogLoader.parse(report);
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("Item") && r.get(1).equals("Barcode")
                && r.get(4).equals("GST") && r.get(5).equals("Total")));
        assertEquals(1, rows.stream().filter(r -> r.get(1).equals("00042A")).count());
        assertTrue(rows.stream().anyMatch(r -> r.get(1).equals("00042A") && r.get(2).equals("3")
                && r.get(3).equals("8.00") && r.get(4).equals("0.72") && r.get(5).equals("8.72")));
        assertTrue(rows.stream().anyMatch(r -> r.get(10).equals("R-01122026-00000001") && r.get(14).equals("Cash")));
    }
}
