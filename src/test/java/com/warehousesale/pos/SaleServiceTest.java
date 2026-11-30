package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contract: POS-SALE-002/003/004/005/006 and POS-HIST-001. */
class SaleServiceTest {
    @TempDir Path directory;

    private SaleService service(PosRepository repo) {
        return new SaleService(repo, Map.of(
                "0001", new Product("Low price", new BigDecimal("0.03"), "0001"),
                "A2", new Product("Other", new BigDecimal("1.20"), "A2")));
    }

    @Test // POS-SALE-002, POS-SALE-004, POS-SALE-005
    void repeatedAndUnmatchedScansUpdateOnlyMatchingLinesAndPersist() {
        Path db = directory.resolve("scan.db");
        PosRepository repo = new PosRepository(db);
        SaleService checkout = service(repo);
        assertFalse(checkout.scan(""));
        assertFalse(checkout.scan("unknown"));
        assertEquals(new BigDecimal("0.00"), checkout.totals().total());

        assertTrue(checkout.scan("0001"));
        assertTrue(checkout.scan("0001"));
        assertTrue(checkout.scan("A2"));
        assertFalse(checkout.scan("unknown"));
        assertEquals(2, checkout.lines().size());
        assertEquals(2, checkout.lines().get(0).quantity());
        assertEquals(new BigDecimal("1.26"), checkout.totals().subtotal());
        assertEquals(new BigDecimal("0.11"), checkout.totals().gst());
        assertEquals(new BigDecimal("1.37"), checkout.totals().total());
        assertEquals(checkout.lines(), service(new PosRepository(db)).lines());
    }

    @Test // POS-SALE-003, POS-SALE-004, POS-SALE-005
    void quantityEditsRejectInvalidValuesWithoutChangingDurableStateAndRemovalUpdatesTotals() {
        Path db = directory.resolve("edits.db");
        PosRepository repo = new PosRepository(db);
        SaleService checkout = service(repo);
        checkout.scan("A2");
        checkout.setQuantity("A2", "3");
        assertEquals(3, checkout.lines().get(0).quantity());
        assertEquals(new BigDecimal("3.60"), checkout.totals().subtotal());
        for (String invalid : new String[] {"0", "-1", "1.5", "", "abc", "2147483648"}) {
            assertThrows(IllegalArgumentException.class, () -> checkout.setQuantity("A2", invalid), invalid);
            assertEquals(3, new PosRepository(db).loadActive().get(0).quantity(), invalid);
        }
        assertThrows(IllegalArgumentException.class, () -> checkout.setQuantity("missing", "2"));
        assertEquals(3, checkout.lines().get(0).quantity());

        checkout.remove("A2");
        assertTrue(checkout.lines().isEmpty());
        assertEquals(new BigDecimal("0.00"), checkout.totals().total());
        assertTrue(new PosRepository(db).loadActive().isEmpty());
    }

    @Test // POS-SALE-006, POS-HIST-001
    void cancelRecordsNothingAndEmptySaleCannotComplete() {
        Path db = directory.resolve("cancel.db");
        PosRepository repo = new PosRepository(db);
        SaleService checkout = service(repo);
        checkout.scan("A2");
        checkout.cancel();
        assertTrue(checkout.lines().isEmpty());
        assertTrue(new PosRepository(db).loadActive().isEmpty());
        assertTrue(repo.listSales().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> checkout.complete("Cash"));
        assertTrue(repo.listSales().isEmpty());
    }

    @Test // POS-HIST-001, POS-PAY-001
    void completionRequiresAvailablePaymentMethodAndSavesChoice() {
        PosRepository repo = new PosRepository(directory.resolve("payment-choice.db"));
        SaleService checkout = service(repo);
        checkout.scan("A2");
        assertThrows(IllegalArgumentException.class, () -> checkout.complete("Unavailable"));
        assertEquals(1, checkout.lines().size());
        assertEquals(1, repo.loadActive().size());
        CompletedSale sale = checkout.complete("NETS");
        assertEquals("NETS", sale.paymentMethod());
        assertEquals("NETS", repo.getSale(sale.id()).orElseThrow().paymentMethod());
        assertTrue(checkout.lines().isEmpty());
    }

    @Test // POS-CAT-002, POS-SALE-004
    void taxableFlagFromCatalogDoesNotChangeFixedNinePercentGst() throws Exception {
        Path csv = directory.resolve("untaxed.csv");
        Files.writeString(csv, "Taxable,Barcode,Price,Name\nno,T1,1.00,Item\n");
        CatalogLoadResult loaded = new CsvCatalogLoader().load(csv);
        SaleService checkout = new SaleService(new PosRepository(directory.resolve("tax.db")), loaded.products());
        assertTrue(checkout.scan("T1"));
        assertEquals(new BigDecimal("1.00"), checkout.totals().subtotal());
        assertEquals(new BigDecimal("0.09"), checkout.totals().gst());
        assertEquals(new BigDecimal("1.09"), checkout.totals().total());
    }

    @Test // POS-SALE-005
    void failedPersistenceLeavesMemoryAndDatabaseAlignedForNextEdit() throws Exception {
        Path db = directory.resolve("failed-save.db");
        PosRepository repo = new PosRepository(db);
        SaleService checkout = service(repo);
        assertTrue(checkout.scan("A2"));
        SaleLine original = checkout.lines().get(0);

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER fail_active_insert BEFORE INSERT ON active_items "
                    + "BEGIN SELECT RAISE(ABORT, 'injected save failure'); END");
        }

        assertThrows(RuntimeException.class, () -> checkout.scan("0001"));
        assertEquals(java.util.List.of(original), checkout.lines());
        assertEquals(new BigDecimal("1.31"), checkout.totals().total());
        assertEquals(checkout.lines(), new PosRepository(db).loadActive());

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER fail_active_insert");
        }

        checkout.setQuantity("A2", "2");
        assertEquals(2, checkout.lines().get(0).quantity());
        assertEquals(checkout.lines(), new PosRepository(db).loadActive());
        assertTrue(checkout.scan("0001"));
        assertEquals(2, checkout.lines().size());
        assertEquals(checkout.lines(), new PosRepository(db).loadActive());
    }
}
