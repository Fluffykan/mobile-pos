package com.warehousesale.pos;

import static com.warehousesale.pos.SaleService.LastSixScanResult.*;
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
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Last-six-character backup entry contract: SDE-02 through SDE-08. */
class SixDigitEntryTest {
    @TempDir(factory = WorkspaceTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    public static final class WorkspaceTempDirFactory implements TempDirFactory {
        @Override public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
                throws Exception {
            Path parent = Path.of("build", "test-tmp");
            Files.createDirectories(parent);
            return Files.createTempDirectory(parent, "six-digit-");
        }
    }

    private static Product product(String barcode, String name, String price) {
        return new Product(name, new BigDecimal(price), barcode);
    }

    private static Map<String, Product> catalog() {
        return Map.of(
                "030985021004", product("030985021004", "Cream", "2.25"),
                "6970541709028B", product("6970541709028B", "Suffixed", "3.10"),
                "6970541709028W", product("6970541709028W", "Letter example", "5.00"),
                "8856891002201-5KG", product("8856891002201-5KG", "Hyphen example", "6.00"),
                "000098", product("000098", "Short", "1.20"),
                "991000004008", product("991000004008", "Zero tail", "4.00"),
                "000001A", product("000001A", "Letter tail", "9.00"));
    }

    @Test // SDE-02
    void completeBarcodeRemainsExactAndRepeatedFullScansIncrementTheSameLine() {
        SaleService service = new SaleService(new PosRepository(directory.resolve("full.db")), catalog());
        assertFalse(service.scan("985021004"));
        assertFalse(service.scan("021004"));
        assertFalse(service.scan("6970541709028b"));
        assertFalse(service.scan("01-5KG"));
        assertFalse(service.scan("09028W"));
        assertTrue(service.scan("030985021004"));
        assertTrue(service.scan("030985021004"));
        assertTrue(service.scan("6970541709028B"));
        assertTrue(service.scan("000098"));
        assertEquals(List.of("030985021004", "6970541709028B"),
                service.lines().stream().limit(2).map(SaleLine::barcode).toList());
        assertEquals(2, service.lines().get(0).quantity());
        assertEquals("000098", service.lines().get(2).barcode());
    }

    @Test // SDE-03, SDE-04, SDE-05, SDE-06
    void sampleLetterAndPunctuationSuffixesMatchExactCaseAndKeepFullIdentity() {
        Path database = directory.resolve("character-suffixes.db");
        PosRepository repository = new PosRepository(database);
        SaleService service = new SaleService(repository, catalog());
        assertEquals(ADDED, service.scanLastSix("01-5KG"));
        assertEquals(ADDED, service.scanLastSix("09028W"));
        assertEquals(ADDED, service.scanLastSix("01-5KG"));
        List<SaleLine> expected = List.of(
                new SaleLine("8856891002201-5KG", "Hyphen example", new BigDecimal("6.00"), 2),
                new SaleLine("6970541709028W", "Letter example", new BigDecimal("5.00"), 1));
        assertEquals(expected, service.lines());
        assertEquals(expected, repository.loadActive());
        SaleTotals before = service.totals();
        for (String absent : List.of("01-5kg", "09028w", "01-5K-", "09028X")) {
            assertEquals(NOT_FOUND, service.scanLastSix(absent), absent);
            assertEquals(expected, service.lines(), absent);
            assertEquals(before, service.totals(), absent);
            assertEquals(expected, repository.loadActive(), absent);
        }
    }

    @Test // SDE-03, SDE-04
    void suppliedWorkbookResolvesBothCharacterSuffixExamples() throws Exception {
        Map<String, Product> products = new XlsxCatalogLoader().load(Path.of(
                "Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx")).products();
        SaleService service = new SaleService(new PosRepository(directory.resolve("sample-characters.db")), products);
        assertEquals(ADDED, service.scanLastSix("01-5KG"));
        assertEquals(ADDED, service.scanLastSix("09028W"));
        assertEquals(List.of("8856891002201-5KG", "6970541709028W"),
                service.lines().stream().map(SaleLine::barcode).toList());
    }

    @Test // SDE-03, SDE-04
    void uniqueLastSixAddsFullCatalogProductAndPersistsItThroughCompletion() throws Exception {
        Path database = directory.resolve("unique.db");
        PosRepository repository = new PosRepository(database);
        SaleService service = new SaleService(repository, catalog());
        assertEquals(ADDED, service.scanLastSix("021004"));
        assertEquals(ADDED, service.scanLastSix("021004"));
        assertEquals(ADDED, service.scanLastSix("000098"));
        assertEquals(ADDED, service.scanLastSix("004008"),
                "A leading zero in the terminal six digits is significant");
        assertEquals(NOT_FOUND, service.scanLastSix("000001"),
                "A letter in the final six barcode characters excludes a product");

        List<SaleLine> active = repository.loadActive();
        assertEquals(3, active.size());
        assertEquals("030985021004", active.get(0).barcode());
        assertEquals("Cream", active.get(0).name());
        assertEquals(new BigDecimal("2.25"), active.get(0).unitPrice());
        assertEquals(2, active.get(0).quantity());
        assertEquals("000098", active.get(1).barcode());
        assertEquals("991000004008", active.get(2).barcode());
        assertEquals("Zero tail", active.get(2).name());
        assertEquals(new BigDecimal("9.70"), service.totals().subtotal());
        assertEquals(new BigDecimal("0.87"), service.totals().gst());

        SaleService restarted = new SaleService(new PosRepository(database), catalog());
        assertEquals(active, restarted.lines(), "The unfinished sale must survive restart");

        CompletedSale completed = restarted.complete("Cash");
        List<SaleLine> saved = new PosRepository(database).getSale(completed.id()).orElseThrow().lines();
        assertEquals(active, saved);
        CompletedSale reprinted = new PosRepository(database).getSale(completed.id()).orElseThrow();
        assertEquals(ReceiptFormatter.receipt(completed), ReceiptFormatter.receipt(reprinted));
        assertTrue(ReceiptFormatter.receipt(reprinted).contains("Cream"));
        assertTrue(ReceiptFormatter.receipt(reprinted).contains("2 x $2.25"));
        String report = SalesReportCsv.format(
                new SalesSummary(completed.completedAt().plusDays(1), null, null, null, List.of()),
                List.of(reprinted));
        assertTrue(CsvTextParser.parse(report).stream().anyMatch(row -> row.size() >= 2
                && "Zero tail".equals(row.get(0)) && "991000004008".equals(row.get(1))),
                "Top Selling Items must use the full saved barcode");
    }

    @Test // SDE-05, SDE-06
    void invalidAndMissingSuffixesLeaveActiveAndDurableSaleUntouched() {
        Path database = directory.resolve("rejected.db");
        PosRepository repository = new PosRepository(database);
        SaleService service = new SaleService(repository, catalog());
        assertTrue(service.scan("030985021004"));
        List<SaleLine> before = service.lines();
        SaleTotals totals = service.totals();
        for (String invalid : new String[] {null, "", "12345", "1234567", "01-5K", "01-5KGx"}) {
            assertEquals(INVALID, service.scanLastSix(invalid), String.valueOf(invalid));
            assertEquals(before, service.lines(), String.valueOf(invalid));
            assertEquals(totals, service.totals(), String.valueOf(invalid));
            assertEquals(before, repository.loadActive(), String.valueOf(invalid));
        }
        assertEquals(NOT_FOUND, service.scanLastSix("999999"));
        assertEquals(NOT_FOUND, service.scanLastSix("１２３４５６"),
                "Exactly six non-ASCII characters are a valid entry with no matching barcode");
        assertEquals(NOT_FOUND, service.scanLastSix("12 456"),
                "An embedded space is a character and must be matched literally");
        assertEquals(before, service.lines());
        assertEquals(totals, service.totals());
        assertEquals(before, repository.loadActive());
    }

    @Test // SDE-07
    void duplicateTerminalDigitsInSuppliedWorkbookAreAmbiguous() throws Exception {
        Path sample = Path.of("Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx");
        Map<String, Product> products = new XlsxCatalogLoader().load(sample).products();
        assertTrue(products.containsKey("9335153000098"));
        assertTrue(products.containsKey("9338598000098"));
        Path database = directory.resolve("ambiguous.db");
        PosRepository repository = new PosRepository(database);
        SaleService service = new SaleService(repository, products);
        assertTrue(service.scan("9335153000098"));
        List<SaleLine> before = service.lines();
        SaleTotals totals = service.totals();
        assertEquals(AMBIGUOUS, service.scanLastSix("000098"));
        assertEquals(before, service.lines());
        assertEquals(totals, service.totals());
        assertEquals(before, repository.loadActive());
    }

    @Test // SDE-08
    void noLoadedCatalogAllowsNeitherEntryModeToAddAnItem() {
        PosRepository repository = new PosRepository(directory.resolve("empty.db"));
        SaleService service = new SaleService(repository, Map.of());
        assertFalse(service.scan("030985021004"));
        assertEquals(NOT_FOUND, service.scanLastSix("021004"));
        assertTrue(service.lines().isEmpty());
        assertTrue(repository.loadActive().isEmpty());
    }

    @Test // SDE-03, SDE-04
    void sixCharacterBarcodeMatchesItselfButShorterAndPartialDigitsDoNot() {
        SaleService service = new SaleService(new PosRepository(directory.resolve("terminal.db")),
                Map.of("12345", product("12345", "Too short", "1.00"),
                        "000098", product("000098", "Exactly six", "1.00"),
                        "1234567", product("1234567", "Seven digits", "1.00")));
        assertEquals(NOT_FOUND, service.scanLastSix("012345"));
        assertEquals(NOT_FOUND, service.scanLastSix("123456"),
                "The first six characters of a longer barcode are not its suffix");
        assertEquals(ADDED, service.scanLastSix("000098"));
        assertEquals("000098", service.lines().getFirst().barcode());
    }

    @Test // SDE-04
    void failedDatabaseWriteDuringUniqueMatchLeavesSaleIntactAndAllowsRetry() throws Exception {
        Path database = directory.resolve("failed-backup-write.db");
        PosRepository repository = new PosRepository(database);
        SaleService service = new SaleService(repository, catalog());
        assertTrue(service.scan("6970541709028B"));
        List<SaleLine> before = service.lines();
        SaleTotals totals = service.totals();

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TRIGGER fail_backup_insert BEFORE INSERT ON active_items "
                    + "BEGIN SELECT RAISE(ABORT, 'injected save failure'); END");
        }
        assertThrows(RuntimeException.class, () -> service.scanLastSix("021004"));
        assertEquals(before, service.lines());
        assertEquals(totals, service.totals());
        assertEquals(before, new PosRepository(database).loadActive());

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER fail_backup_insert");
        }
        assertEquals(ADDED, service.scanLastSix("021004"));
        assertEquals(2, new PosRepository(database).loadActive().size());
    }
}
