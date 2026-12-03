package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Excel barcode and CSV parity contract: EXCEL-BARCODE-002 through EXCEL-BARCODE-006. */
class SalesReportXlsxTest {
    @TempDir(factory = WorkspaceTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 12, 3, 15, 4, 31);

    public static final class WorkspaceTempDirFactory implements TempDirFactory {
        @Override public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
                throws Exception {
            Path parent = Path.of("build", "test-tmp");
            Files.createDirectories(parent);
            return Files.createTempDirectory(parent, "xlsx-report-");
        }
    }

    private static SalesSummary summary(LocalDate from, LocalDate to) {
        return new SalesSummary(GENERATED, from, to, null, List.of());
    }

    private static CompletedSale sale(String id, LocalDateTime completedAt, String payment, SaleLine... lines) {
        List<SaleLine> items = List.of(lines);
        SaleTotals totals = SaleTotals.from(items);
        return new CompletedSale(id, completedAt, items, totals.subtotal(), totals.gst(), totals.total(), payment);
    }

    private record Cell(String value, String type, boolean formula) { }

    private record Workbook(Map<String, Cell> cells, List<String> entries, double barcodeWidth) {
        String value(int row, int column) {
            Cell cell = cells.get(address(row, column));
            return cell == null ? "" : cell.value();
        }
        Cell cell(int row, int column) { return cells.get(address(row, column)); }
    }

    private static String address(int row, int column) {
        StringBuilder letters = new StringBuilder();
        for (int value = column; value > 0; value = (value - 1) / 26)
            letters.insert(0, (char) ('A' + (value - 1) % 26));
        return letters + Integer.toString(row);
    }

    private static Document xml(ZipFile zip, String entryName) throws Exception {
        ZipEntry entry = zip.getEntry(entryName);
        assertNotNull(entry, "Missing workbook part " + entryName);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        try (InputStream input = zip.getInputStream(entry)) {
            return factory.newDocumentBuilder().parse(input);
        }
    }

    private static String text(Element element, String tagName) {
        NodeList nodes = element.getElementsByTagName(tagName);
        if (nodes.getLength() == 0) return "";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < nodes.getLength(); i++) result.append(nodes.item(i).getTextContent());
        return result.toString();
    }

    private static Workbook read(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<String> entries = zip.stream().map(ZipEntry::getName).toList();
            assertTrue(entries.contains("[Content_Types].xml"), "File must be a real OOXML workbook");
            assertTrue(entries.contains("xl/workbook.xml"));
            Document sheet = xml(zip, "xl/worksheets/sheet1.xml");
            List<String> shared = new ArrayList<>();
            if (zip.getEntry("xl/sharedStrings.xml") != null) {
                Document strings = xml(zip, "xl/sharedStrings.xml");
                NodeList items = strings.getElementsByTagName("si");
                for (int i = 0; i < items.getLength(); i++) shared.add(text((Element) items.item(i), "t"));
            }
            Map<String, Cell> cells = new HashMap<>();
            NodeList cellElements = sheet.getElementsByTagName("c");
            for (int i = 0; i < cellElements.getLength(); i++) {
                Element cell = (Element) cellElements.item(i);
                String type = cell.getAttribute("t");
                String raw = "inlineStr".equals(type) ? text(cell, "t") : text(cell, "v");
                String value = "s".equals(type) ? shared.get(Integer.parseInt(raw)) : raw;
                cells.put(cell.getAttribute("r"), new Cell(value, type,
                        cell.getElementsByTagName("f").getLength() > 0));
            }
            double barcodeWidth = 0;
            NodeList columns = sheet.getElementsByTagName("col");
            for (int i = 0; i < columns.getLength(); i++) {
                Element column = (Element) columns.item(i);
                if (Integer.parseInt(column.getAttribute("min")) <= 2
                        && Integer.parseInt(column.getAttribute("max")) >= 2)
                    barcodeWidth = Double.parseDouble(column.getAttribute("width"));
            }
            return new Workbook(cells, entries, barcodeWidth);
        }
    }

    private static int rowWith(Workbook workbook, int column, String value) {
        for (int row = 1; row <= 100; row++) if (value.equals(workbook.value(row, column))) return row;
        throw new AssertionError("Workbook missing " + value + " in column " + column);
    }

    private static void assertText(Cell cell, String expected) {
        assertNotNull(cell, "Missing text cell: " + expected);
        assertEquals(expected, cell.value());
        assertTrue(cell.type().equals("s") || cell.type().equals("inlineStr") || cell.type().equals("str"),
                "Text must have an explicit string cell type: " + expected);
        assertFalse(cell.formula(), "Text must not become an Excel formula: " + expected);
    }

    @Test // EXCEL-BARCODE-002, EXCEL-BARCODE-003, EXCEL-BARCODE-004, EXCEL-BARCODE-005
    void xlsxKeepsLongLeadingZeroAndFormulaLikeBarcodesAsVisibleLiteralText() throws Exception {
        String[] barcodes = {"0032882058", "030985021004", "5010724539316", "=EVAL", "+PLUS", "-MINUS", "@AT"};
        String[] names = {"=item", "+item", "-item", "@item", "Item, \"quoted\"", "Item\nline", "Plain"};
        SaleLine[] lines = new SaleLine[barcodes.length];
        for (int i = 0; i < lines.length; i++)
            lines[i] = new SaleLine(barcodes[i], names[i], new BigDecimal("1.00"), 1);
        CompletedSale sale = sale("first", LocalDateTime.of(2026, 12, 1, 9, 0), "=Payment", lines);
        SalesSummary period = summary(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1));
        Path destination = directory.resolve("barcodes.xlsx");
        SalesReportXlsx.write(destination, period, List.of(sale));

        Workbook workbook = read(destination);
        assertTrue(workbook.barcodeWidth() >= "5010724539316".length() + 2,
                "Barcode column B must visibly fit the supplied long identifiers");
        for (String barcode : barcodes) {
            int row = rowWith(workbook, 2, barcode);
            assertText(workbook.cell(row, 2), barcode);
            assertFalse(workbook.cell(row, 2).value().matches("(?i).*e\\+[0-9]+.*"));
        }
        for (String name : names) {
            int row = rowWith(workbook, 1, name);
            assertText(workbook.cell(row, 1), name);
        }
        assertText(workbook.cell(3, 15), "=Payment");
        assertTrue(workbook.cells().values().stream().noneMatch(Cell::formula),
                "No report cell may contain an Excel formula");
        assertTrue(workbook.entries().stream().noneMatch(entry -> entry.contains("externalLinks")
                        || entry.endsWith("vbaProject.bin")),
                "Report must contain no external links or macros");

        List<List<String>> csv = CsvTextParser.parse(SalesReportCsv.format(period, List.of(sale)));
        for (String barcode : barcodes) {
            assertTrue(csv.stream().anyMatch(row -> row.get(1).equals(barcode)),
                    "CSV must preserve the same raw barcode: " + barcode);
        }
    }

    @Test // EXCEL-BARCODE-002, EXCEL-BARCODE-005, EXCEL-BARCODE-006
    void workbookAndCsvHaveMatchingCellsAndOldestFirstTransactions() throws Exception {
        CompletedSale later = sale("later", LocalDateTime.of(2026, 12, 2, 10, 0), "NETS",
                new SaleLine("030985021004", "Later", new BigDecimal("2.00"), 1));
        CompletedSale earlier = sale("earlier", LocalDateTime.of(2026, 12, 1, 8, 0), "Cash",
                new SaleLine("0032882058", "First", new BigDecimal("1.00"), 2),
                new SaleLine("5010724539316", "Second", new BigDecimal("3.00"), 1));
        SalesSummary period = summary(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2));
        assertSameReportValues(period, List.of(later, earlier), directory.resolve("full.xlsx"));
        Workbook populated = read(directory.resolve("full.xlsx"));
        for (Cell numeric : List.of(populated.cell(rowWith(populated, 1, "Completed Orders"), 2),
                populated.cell(rowWith(populated, 1, "Gross Subtotal"), 2), populated.cell(3, 17))) {
            assertNotNull(numeric);
            assertTrue(numeric.type().isEmpty() || numeric.type().equals("n"),
                    "Counts and money should be numeric workbook cells");
        }

        SalesSummary emptyPeriod = summary(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10));
        Path emptyFile = directory.resolve("empty.xlsx");
        assertSameReportValues(emptyPeriod, List.of(later, earlier), emptyFile);
        Workbook empty = read(emptyFile);
        assertEquals("0", empty.value(rowWith(empty, 1, "Completed Orders"), 2));
        assertEquals("TOP SELLING ITEMS", empty.value(rowWith(empty, 1, "TOP SELLING ITEMS"), 1));
        assertEquals("TRANSACTIONS", empty.value(1, 11));
        assertEquals("Item", empty.value(rowWith(empty, 1, "TOP SELLING ITEMS") + 1, 1));
        assertEquals("Receipt Number", empty.value(2, 11));
        assertEquals("", empty.value(3, 11));
    }

    @Test // EXCEL-BARCODE-001, EXCEL-BARCODE-007 (file writer and recovery)
    void failedDestinationCanBeRetriedWithoutChangingSavedSales() throws Exception {
        Path db = directory.resolve("saved.db");
        PosRepository repository = new PosRepository(db, Clock.fixed(
                GENERATED.minusMinutes(1).toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        CompletedSale sale = repository.complete(List.of(new SaleLine("0032882058", "Saved",
                new BigDecimal("1.00"), 1)), "Cash");
        SalesSummary period = summary(null, null);
        assertTrue(SalesReportXlsx.suggestedFileName(null, null).endsWith(".xlsx"));
        assertThrows(IOException.class, () -> SalesReportXlsx.write(directory, period, repository.listSales()),
                "Writing to an existing directory must report a file failure");
        assertEquals(List.of(sale.id()), repository.listSales().stream().map(CompletedSale::id).toList());

        Path retry = directory.resolve("retry.xlsx");
        SalesReportXlsx.write(retry, period, repository.listSales());
        Workbook result = read(retry);
        assertEquals("0032882058", result.value(rowWith(result, 2, "0032882058"), 2));
        assertEquals(List.of(sale.id()), repository.listSales().stream().map(CompletedSale::id).toList());
    }

    private static void assertSameReportValues(SalesSummary summary, List<CompletedSale> sales, Path file)
            throws Exception {
        SalesReportXlsx.write(file, summary, sales);
        Workbook workbook = read(file);
        List<List<String>> csv = CsvTextParser.parse(SalesReportCsv.format(summary, sales));
        for (int row = 0; row < csv.size(); row++) {
            for (int column = 0; column < 21; column++) {
                String expected = csv.get(row).get(column);
                Cell actual = workbook.cell(row + 1, column + 1);
                if (expected.isEmpty()) {
                    assertTrue(actual == null || actual.value().isEmpty(), address(row + 1, column + 1));
                } else {
                    assertNotNull(actual, address(row + 1, column + 1));
                    if (actual.type().isEmpty() || actual.type().equals("n"))
                        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual.value())),
                                address(row + 1, column + 1));
                    else assertEquals(expected, actual.value(), address(row + 1, column + 1));
                }
            }
        }
        if (summary.from().equals(LocalDate.of(2026, 12, 1))) {
            CompletedSale earliest = sales.stream().min(java.util.Comparator.comparing(CompletedSale::completedAt))
                    .orElseThrow();
            assertEquals(earliest.receiptNumber(), workbook.value(3, 11));
            assertEquals("First", workbook.value(3, 16));
            assertEquals("Second", workbook.value(4, 16));
            assertEquals("Later", workbook.value(5, 16));
        }
    }
}
