package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contract: POS-SALE-005/006, POS-STASH-001/002/003, POS-HIST-001/002/003/006. */
class PosRepositoryTest {
    @TempDir Path directory;

    private static SaleLine line(String barcode, String name, String price, int quantity) {
        return new SaleLine(barcode, name, new BigDecimal(price), quantity);
    }

    @Test // POS-SALE-005, POS-HIST-003
    void recoversActiveAndHistoryFromDatabaseWithoutCatalog() {
        Path db = directory.resolve("recovery.db");
        PosRepository first = new PosRepository(db);
        SaleLine oldCatalogItem = line("030985021004", "Old catalog name", "2.25", 3);
        first.saveActive(List.of(oldCatalogItem));

        PosRepository afterRestart = new PosRepository(db);
        assertEquals(List.of(oldCatalogItem), afterRestart.loadActive());
        assertEquals(new BigDecimal("7.36"), SaleTotals.from(afterRestart.loadActive()).total());

        CompletedSale completed = afterRestart.complete(afterRestart.loadActive());
        assertTrue(afterRestart.loadActive().isEmpty());
        PosRepository anotherRestart = new PosRepository(db);
        CompletedSale saved = anotherRestart.getSale(completed.id()).orElseThrow();
        assertEquals(List.of(oldCatalogItem), saved.lines());
        assertEquals(new BigDecimal("6.75"), saved.subtotal());
        assertEquals(new BigDecimal("0.61"), saved.gst());
        assertEquals(new BigDecimal("7.36"), saved.total());
        assertEquals(completed.completedAt(), saved.completedAt());
    }

    @Test // POS-SALE-005, POS-HIST-002
    void failedActiveRewriteDoesNotErasePreviouslySavedSale() {
        Path db = directory.resolve("atomic.db");
        PosRepository repo = new PosRepository(db);
        SaleLine original = line("A", "Original", "1.00", 2);
        repo.saveActive(List.of(original));

        assertThrows(RuntimeException.class, () -> repo.saveActive(List.of(
                line("B", "New", "2.00", 1), line("B", "Duplicate", "3.00", 1))));

        assertEquals(List.of(original), new PosRepository(db).loadActive(),
                "An interrupted or failed rewrite must not leave a partial active sale");
    }

    @Test // POS-STASH-001, POS-STASH-002, POS-STASH-003
    void stashSurvivesRestartAndResumeMovesItBackToActive() {
        Path db = directory.resolve("stash.db");
        PosRepository repo = new PosRepository(db);
        SaleLine first = line("A", "Small one", "0.03", 1);
        SaleLine second = line("B", "Small two", "0.03", 1);
        repo.saveActive(List.of(first, second));
        String id = repo.stashActive();
        assertTrue(repo.loadActive().isEmpty());
        assertEquals(0, repo.listSales().size());

        PosRepository restarted = new PosRepository(db);
        assertEquals(1, restarted.listStashes().size());
        StashRecord stash = restarted.listStashes().get(0);
        assertEquals(id, stash.id());
        assertNotNull(stash.createdAt());
        assertEquals(2, stash.itemCount());
        assertEquals(new BigDecimal("0.07"), stash.total(), "Stash total follows sale GST rounding");

        restarted.resumeStash(id);
        assertEquals(List.of(first, second), restarted.loadActive());
        assertTrue(restarted.listStashes().isEmpty());
        assertTrue(restarted.listSales().isEmpty());
    }

    @Test // POS-STASH-003, POS-SALE-006
    void resumeCannotOverwriteActiveAndDeletingStashLeavesActiveAndHistoryAlone() {
        Path db = directory.resolve("resume.db");
        PosRepository repo = new PosRepository(db);
        SaleLine stashedLine = line("S", "Stashed", "2.00", 1);
        SaleLine activeLine = line("A", "Active", "3.00", 2);
        repo.saveActive(List.of(stashedLine));
        String id = repo.stashActive();
        repo.saveActive(List.of(activeLine));

        assertThrows(IllegalStateException.class, () -> repo.resumeStash(id));
        assertEquals(List.of(activeLine), repo.loadActive());
        assertEquals(1, repo.listStashes().size());
        repo.deleteStash(id);
        assertTrue(repo.listStashes().isEmpty());
        assertEquals(List.of(activeLine), repo.loadActive());
        assertTrue(repo.listSales().isEmpty());

        repo.cancelActive();
        assertTrue(new PosRepository(db).loadActive().isEmpty());
        assertTrue(repo.listSales().isEmpty());
    }

    @Test // POS-STASH-002, POS-STASH-004
    void readsStashDetailsAndDeletesSelectedBatchWithoutTouchingOtherSales() {
        PosRepository repo = new PosRepository(directory.resolve("batch-stashes.db"));
        SaleLine firstLine = line("A", "First", "1.00", 2);
        SaleLine secondLine = line("B", "Second", "3.00", 1);
        SaleLine survivorLine = line("C", "Survivor", "4.00", 1);
        repo.saveActive(List.of(firstLine));
        String first = repo.stashActive();
        repo.saveActive(List.of(secondLine));
        String second = repo.stashActive();
        repo.saveActive(List.of(survivorLine));
        String survivor = repo.stashActive();

        assertEquals(List.of(firstLine), repo.getStashLines(first));
        assertEquals(List.of(secondLine), repo.getStashLines(second));
        repo.deleteStashes(List.of(first, second));

        assertEquals(List.of(survivor), repo.listStashes().stream().map(StashRecord::id).toList());
        assertEquals(List.of(survivorLine), repo.getStashLines(survivor));
        assertTrue(repo.getStashLines(first).isEmpty());
        assertTrue(repo.getStashLines(second).isEmpty());
        assertTrue(repo.loadActive().isEmpty());
        assertTrue(repo.listSales().isEmpty());
    }

    @Test // POS-HIST-001, POS-HIST-002, POS-HIST-003, POS-HIST-006
    void completionStoresOneSnapshotClearsActiveAndDeletionRemovesOnlySelectedSale() {
        Path db = directory.resolve("history.db");
        PosRepository repo = new PosRepository(db);
        assertThrows(IllegalArgumentException.class, () -> repo.complete(List.of()));
        assertTrue(repo.listSales().isEmpty());

        SaleLine sold = line("001A", "Original name", "3.50", 2);
        repo.saveActive(List.of(sold));
        CompletedSale first = repo.complete(repo.loadActive());
        assertEquals(1, repo.listSales().size());
        assertTrue(repo.loadActive().isEmpty());
        assertEquals(List.of(sold), repo.getSale(first.id()).orElseThrow().lines());

        repo.saveActive(List.of(line("001A", "Changed catalog name", "9.00", 1)));
        CompletedSale second = repo.complete(repo.loadActive());
        assertEquals(2, new PosRepository(db).listSales().size());
        assertEquals(List.of(sold), repo.getSale(first.id()).orElseThrow().lines(),
                "A later catalog or sale edit cannot rewrite historical item details");

        repo.deleteSale(second.id());
        assertTrue(repo.getSale(second.id()).isEmpty());
        assertEquals(List.of(first.id()), repo.listSales().stream().map(CompletedSale::id).toList());
    }

    @Test // POS-HIST-006
    void batchHistoryDeletionRemovesOnlyChosenSalesAndTheirItems() {
        PosRepository repo = new PosRepository(directory.resolve("batch-history.db"));
        CompletedSale first = repo.complete(List.of(line("A", "First", "1.00", 1)));
        CompletedSale second = repo.complete(List.of(line("B", "Second", "2.00", 1)));
        CompletedSale survivor = repo.complete(List.of(line("C", "Survivor", "3.00", 1)));

        repo.deleteSales(List.of(first.id(), second.id()));

        assertTrue(repo.getSale(first.id()).isEmpty());
        assertTrue(repo.getSale(second.id()).isEmpty());
        assertEquals(List.of(survivor.id()), repo.listSales().stream().map(CompletedSale::id).toList());
        assertEquals(List.of(line("C", "Survivor", "3.00", 1)), repo.getSale(survivor.id()).orElseThrow().lines());
    }

    @Test // POS-PAY-001, POS-HIST-001
    void paymentMethodsPersistAndHistoricalSaleKeepsRemovedMethod() {
        Path db=directory.resolve("payments.db");
        PosRepository repo=new PosRepository(db);
        assertEquals(List.of("Cash", "Credit/Debit Card", "Paynow QR", "NETS"),repo.listPaymentMethods());
        assertThrows(IllegalArgumentException.class,()->repo.addPaymentMethod(" cash "));
        assertThrows(IllegalArgumentException.class,()->repo.addPaymentMethod(" "));
        repo.addPaymentMethod("Bank transfer");
        CompletedSale sale=repo.complete(List.of(line("A","Apple","1.00",1)),"Bank transfer");
        repo.deletePaymentMethod("Bank transfer");
        PosRepository restarted=new PosRepository(db);
        assertFalse(restarted.listPaymentMethods().contains("Bank transfer"));
        assertEquals("Bank transfer",restarted.getSale(sale.id()).orElseThrow().paymentMethod());
        assertTrue(ReceiptFormatter.receipt(restarted.getSale(sale.id()).orElseThrow()).contains("Payment: Bank transfer"));
        assertThrows(IllegalArgumentException.class,()->restarted.complete(List.of(line("B","Banana","2.00",1)),"Bank transfer"));
        restarted.deletePaymentMethod("Cash");restarted.deletePaymentMethod("Credit/Debit Card");restarted.deletePaymentMethod("Paynow QR");
        assertThrows(IllegalStateException.class,()->restarted.deletePaymentMethod("NETS"));
        assertEquals(List.of("NETS"),new PosRepository(db).listPaymentMethods());
    }

    @Test // POS-PAY-001, existing database migration
    void addsPaymentColumnToExistingSales() throws Exception {
        Path db=directory.resolve("legacy-payments.db");
        try(java.sql.Connection c=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db.toAbsolutePath());
            java.sql.Statement s=c.createStatement()) {
            s.execute("CREATE TABLE sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL)");
            s.execute("INSERT INTO sales VALUES('legacy','2026-12-01T12:00:00','1.00','0.09','1.09')");
        }
        PosRepository repo=new PosRepository(db);
        assertEquals("Unknown",repo.getSale("legacy").orElseThrow().paymentMethod());
        assertEquals(4,repo.listPaymentMethods().size());
        assertEquals("Unknown",new PosRepository(db).getSale("legacy").orElseThrow().paymentMethod());
    }
}
