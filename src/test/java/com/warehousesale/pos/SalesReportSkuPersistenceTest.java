package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SalesReportSkuPersistenceTest {
    @TempDir Path directory;

    @Test
    void catalogSkuSurvivesQuantityEditStashRestartAndCompletion() throws Exception {
        Path catalogFile = directory.resolve("products.csv");
        Files.writeString(catalogFile, "Name,Price,Barcode,SKU\nApple,1.00,0001,00123\n");
        Map<String, Product> catalog = new CsvCatalogLoader().load(catalogFile).products();
        Path database = directory.resolve("new.db");
        PosRepository repo = new PosRepository(database);
        SaleService service = new SaleService(repo, catalog);
        assertTrue(service.scan("0001"));
        service.setQuantity("0001", "3");
        assertEquals("00123", repo.loadActive().get(0).sku());
        String stash = service.stash();
        PosRepository restarted = new PosRepository(database);
        assertEquals("00123", restarted.getStashLines(stash).get(0).sku());
        restarted.resumeStash(stash);
        CompletedSale completed = restarted.complete(restarted.loadActive());
        assertEquals("00123", new PosRepository(database).getSale(completed.id()).orElseThrow().lines().get(0).sku());
    }

    @Test
    void openingLegacyDatabaseRetainsSaleWithBlankSku() throws Exception {
        Path database = directory.resolve("legacy.db");
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL)");
            statement.execute("CREATE TABLE sale_items(sale_id TEXT NOT NULL,barcode TEXT NOT NULL,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL,PRIMARY KEY(sale_id,barcode))");
            statement.execute("INSERT INTO sales VALUES('OLD','2026-12-01T10:00:00','1.00','0.09','1.09')");
            statement.execute("INSERT INTO sale_items VALUES('OLD','0001','Old Apple','1.00',1)");
        }
        PosRepository repository = new PosRepository(database);
        CompletedSale old = repository.getSale("OLD").orElseThrow();
        assertEquals("", old.lines().get(0).sku());
        assertEquals("Unknown", old.paymentMethod());
        assertEquals(new BigDecimal("1.09"), old.total());
        assertEquals(1, repository.listSales().size());
    }
}
