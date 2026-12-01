package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.CleanupMode;

/** PAYNOW-001/002/003/006/007/008/010/011: durable PayNow destination contracts. */
class PayNowPersistenceTest {
    @TempDir(factory = PayNowTestTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    private static SaleLine item() {
        return new SaleLine("001A", "Widget", new BigDecimal("1.20"), 1);
    }

    @Test // PAYNOW-001, PAYNOW-002, PAYNOW-003, PAYNOW-006
    void uenSettingTrimsPersistsAndOnlyAffectsLaterSales() {
        Path db = directory.resolve("uen-setting.db");
        PosRepository repo = new PosRepository(db);
        assertEquals("", repo.getSetting("paynow_uen"));
        CompletedSale before = repo.complete(List.of(item()), "Cash");

        repo.saveSetting("paynow_uen", "  201912345Z  ");
        assertEquals("201912345Z", new PosRepository(db).getSetting("paynow_uen"));
        CompletedSale configured = new PosRepository(db).complete(List.of(item()), "NETS");
        repo.saveSetting("paynow_uen", "201912345Z");
        repo.saveSetting("paynow_uen", "12345678A");
        CompletedSale changed = repo.complete(List.of(item()), "Paynow QR");
        repo.saveSetting("paynow_uen", "   ");
        CompletedSale cleared = repo.complete(List.of(item()), "Cash");

        PosRepository restarted = new PosRepository(db);
        assertEquals("", restarted.getSetting("paynow_uen"));
        assertUnset(restarted.getSale(before.id()).orElseThrow().paynowUen());
        assertEquals("201912345Z", restarted.getSale(configured.id()).orElseThrow().paynowUen());
        assertEquals("12345678A", restarted.getSale(changed.id()).orElseThrow().paynowUen());
        assertUnset(restarted.getSale(cleared.id()).orElseThrow().paynowUen());
        assertEquals("NETS", restarted.getSale(configured.id()).orElseThrow().paymentMethod());
        assertEquals("Paynow QR", restarted.getSale(changed.id()).orElseThrow().paymentMethod());
        assertEquals(new BigDecimal("1.31"), restarted.getSale(configured.id()).orElseThrow().total());
        assertEquals(4, restarted.listSales().size());
    }

    @Test // PAYNOW-002
    void invalidUenLeavesPreviousSettingAndAllowsCorrection() {
        Path db = directory.resolve("invalid-uen.db");
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        for (String invalid : List.of("201912345Z\nBAD", "201912345!", "123", "201912345Z-MUCH-TOO-LONG")) {
            assertThrows(IllegalArgumentException.class,
                    () -> repo.saveSetting("paynow_uen", invalid), invalid);
            assertEquals("201912345Z", new PosRepository(db).getSetting("paynow_uen"), invalid);
        }
        repo.saveSetting("paynow_uen", "12345678A");
        assertEquals("12345678A", new PosRepository(db).getSetting("paynow_uen"));
    }

    @Test // PAYNOW-003, PAYNOW-010
    void failedCompletionRollsBackSaleUenAndActiveStateThenRetrySavesOnce() throws Exception {
        Path db = directory.resolve("failed-completion.db");
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        repo.saveActive(List.of(item()));
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER reject_sale_item BEFORE INSERT ON sale_items "
                    + "BEGIN SELECT RAISE(ABORT, 'injected item write failure'); END");
        }

        assertThrows(RuntimeException.class, () -> repo.complete(repo.loadActive(), "Cash"));
        PosRepository reopened = new PosRepository(db);
        assertTrue(reopened.listSales().isEmpty());
        assertEquals(List.of(item()), reopened.loadActive());
        assertEquals("201912345Z", reopened.getSetting("paynow_uen"));

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER reject_sale_item");
        }
        CompletedSale saved = reopened.complete(reopened.loadActive(), "Cash");
        assertEquals(1, new PosRepository(db).listSales().size());
        assertTrue(new PosRepository(db).loadActive().isEmpty());
        assertEquals("201912345Z", new PosRepository(db).getSale(saved.id()).orElseThrow().paynowUen());
    }

    @Test // PAYNOW-011, PAYNOW-007, PAYNOW-008
    void migratesLegacySaleWithoutChangingExistingFields() throws Exception {
        Path db = directory.resolve("legacy-paynow.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL,payment_method TEXT NOT NULL,receipt_number TEXT NOT NULL)");
            statement.execute("CREATE TABLE sale_items(sale_id TEXT NOT NULL,barcode TEXT NOT NULL,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL,sku TEXT NOT NULL DEFAULT '',PRIMARY KEY(sale_id,barcode))");
            statement.execute("INSERT INTO sales VALUES('legacy','2026-12-01T10:00:00','2.40','0.22','2.62','NETS','R-01122026-00000000')");
            statement.execute("INSERT INTO sale_items VALUES('legacy','001A','Widget','1.20',2,'SKU-1')");
        }

        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale old = new PosRepository(db).getSale("legacy").orElseThrow();
        assertUnset(old.paynowUen());
        assertEquals("R-01122026-00000000", old.receiptNumber());
        assertEquals("NETS", old.paymentMethod());
        assertEquals(List.of(new SaleLine("001A", "Widget", new BigDecimal("1.20"), 2, "SKU-1")), old.lines());
        assertEquals(new BigDecimal("2.40"), old.subtotal());
        assertEquals(new BigDecimal("0.22"), old.gst());
        assertEquals(new BigDecimal("2.62"), old.total());
        assertTrue(PayNowQr.payload(old).isEmpty());
        assertEquals(1, repo.listSales().size());
        assertEquals(new BigDecimal("2.62"), new SalesStatistics(repo).overall().total());
    }

    @Test // PAYNOW-006, PAYNOW-007, PAYNOW-011
    void migratedPaynowSaleHasNoHistoricalUenDespiteCurrentSetting() throws Exception {
        Path db = directory.resolve("legacy-paynow-method.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL,payment_method TEXT NOT NULL,receipt_number TEXT NOT NULL)");
            statement.execute("CREATE TABLE sale_items(sale_id TEXT NOT NULL,barcode TEXT NOT NULL,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL,sku TEXT NOT NULL DEFAULT '',PRIMARY KEY(sale_id,barcode))");
            statement.execute("INSERT INTO sales VALUES('old-paynow','2026-12-01T10:00:00','1.00','0.09','1.09','Paynow QR','R-01122026-00000000')");
            statement.execute("INSERT INTO sale_items VALUES('old-paynow','01','Item','1.00',1,'')");
        }
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale old = new PosRepository(db).getSale("old-paynow").orElseThrow();
        assertUnset(old.paynowUen());
        assertEquals("Paynow QR", old.paymentMethod());
        assertEquals("R-01122026-00000000", old.receiptNumber());
        assertEquals(new BigDecimal("1.09"), old.total());
        assertEquals(List.of(new SaleLine("01", "Item", new BigDecimal("1.00"), 1)), old.lines());
        assertTrue(PayNowQr.payload(old).isEmpty());
        assertEquals(new BigDecimal("1.09"), new SalesStatistics(repo).overall().total());
    }

    private static void assertUnset(String uen) {
        assertTrue(uen == null || uen.isBlank(), "A sale without a configured UEN must retain an unset value");
    }
}
