package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;

/** CAT-XLSX-002 through CAT-XLSX-005, CAT-XLSX-007 and CAT-XLSX-008. */
class XlsxCatalogLoaderTest {
    @TempDir(factory = WorkspaceTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;
    private final XlsxCatalogLoader loader = new XlsxCatalogLoader();

    public static final class WorkspaceTempDirFactory implements TempDirFactory {
        @Override public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context)
                throws IOException {
            Path parent = Path.of("build", "test-tmp");
            Files.createDirectories(parent);
            return Files.createTempDirectory(parent, "xlsx-catalog-");
        }
    }

    private record Cell(String value, boolean numeric) {
        static Cell text(String value) { return new Cell(value, false); }
        static Cell number(String value) { return new Cell(value, true); }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String sheet(List<Map<String, Cell>> rows) {
        StringBuilder xml = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int index = 0; index < rows.size(); index++) {
            int row = index + 1;
            xml.append("<row r=\"").append(row).append("\">");
            for (var entry : rows.get(index).entrySet()) {
                String address = entry.getKey() + row;
                Cell cell = entry.getValue();
                if (cell.numeric()) {
                    xml.append("<c r=\"").append(address).append("\"><v>")
                            .append(escape(cell.value())).append("</v></c>");
                } else {
                    xml.append("<c r=\"").append(address).append("\" t=\"inlineStr\"><is><t>")
                            .append(escape(cell.value())).append("</t></is></c>");
                }
            }
            xml.append("</row>");
        }
        return xml.append("</sheetData></worksheet>").toString();
    }

    private static Map<String, Cell> cells(Object... values) {
        Map<String, Cell> row = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) row.put((String) values[i], (Cell) values[i + 1]);
        return row;
    }

    private static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private Path workbook(String filename, List<Map<String, Cell>> data, boolean summarySheet) throws IOException {
        Path file = directory.resolve(filename);
        String mainName = summarySheet ? "Summary Data" : "Wrong Sheet";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            entry(zip, "[Content_Types].xml", """
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    </Types>""");
            entry(zip, "_rels/.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>""");
            entry(zip, "xl/workbook.xml", """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <sheets><sheet name="%s" sheetId="1" r:id="rId1"/>
                    <sheet name="Basic Information" sheetId="2" r:id="rId2"/></sheets></workbook>""".formatted(mainName));
            entry(zip, "xl/_rels/workbook.xml.rels", """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                    </Relationships>""");
            entry(zip, "xl/worksheets/sheet1.xml", sheet(data));
            entry(zip, "xl/worksheets/sheet2.xml", sheet(List.of(
                    cells("A", Cell.text("Product Barcode"), "B", Cell.text("Product Short Name"), "C", Cell.text("Price")),
                    cells("A", Cell.text("metadata-only"), "B", Cell.text("Not a product"), "C", Cell.number("99.00")))));
        }
        return file;
    }

    private static Map<String, Cell> header() {
        return cells("A", Cell.text("Stock"), "B", Cell.text("Price"),
                "C", Cell.text("Product Short Name"), "D", Cell.text("Product Barcode"),
                "E", Cell.text("Category"), "F", Cell.text("Taxable"), "G", Cell.text("SKU"));
    }

    private static Map<String, Cell> product(String price, String name, String barcode) {
        return cells("A", Cell.number("-5"), "B", Cell.number(price), "C", Cell.text(name),
                "D", Cell.text(barcode), "E", Cell.text("ignored"), "F", Cell.text("no"),
                "G", Cell.text("unrelated SKU"));
    }

    @Test // CAT-XLSX-002, CAT-XLSX-003
    void suppliedWorkbookLoadsRealTextBarcodeAndOnlyRelevantFields() throws Exception {
        Path supplied = Path.of("Location_Stock_Level_Report_20261202Location_Stock_Level_Report.xlsx");
        CatalogLoadResult loaded = loader.load(supplied);
        assertTrue(loaded.usable());
        assertEquals(supplied, loaded.source());
        Product original = loaded.products().get("030985021004");
        assertNotNull(original);
        assertEquals("DE Anti Aging Regenerative Night Cream 56g", original.name());
        assertEquals(new BigDecimal("1.00"), original.price());
        assertEquals("030985021004", original.barcode());
        assertEquals("", original.sku());
        assertFalse(loaded.products().containsKey("32882058"));
    }

    @Test // CAT-XLSX-002, CAT-XLSX-003, CAT-XLSX-004
    void reorderedHeadersKeepFullTextBarcodesAndSkipBadRowsWithDiagnostics() throws Exception {
        Path file = workbook("products.xlsx", List.of(header(),
                product("1.25", "First", "0032882058"),
                product("2.50", "Long", "0012345678901234567890"),
                product("3.00", "Suffix", "6970541709028B"),
                product("9.00", "Duplicate", "0032882058"),
                product("1.00", "", "blank-name"),
                product("1.00", "Blank barcode", ""),
                product("-1", "Negative", "negative"),
                product("1.001", "Overprecision", "precision"),
                cells("B", Cell.text("wrong"), "C", Cell.text("Nonnumeric"), "D", Cell.text("nonnumeric")),
                cells("C", Cell.text("Missing price"), "D", Cell.text("missing-price")),
                cells("B", Cell.text(""), "C", Cell.text("Blank price"), "D", Cell.text("blank-price")),
                cells("A", Cell.number("99"))), true);
        CatalogLoadResult loaded = loader.load(file);
        assertEquals(3, loaded.products().size());
        assertEquals(new BigDecimal("1.25"), loaded.products().get("0032882058").price());
        assertEquals("First", loaded.products().get("0032882058").name());
        assertFalse(loaded.products().containsKey("32882058"));
        assertTrue(loaded.products().containsKey("0012345678901234567890"));
        assertTrue(loaded.products().containsKey("6970541709028B"));
        assertFalse(loaded.products().containsKey("6970541709028b"));
        assertFalse(loaded.products().containsKey("metadata-only"));
        assertEquals("", loaded.products().get("0032882058").sku());
        assertEquals(9, loaded.diagnostics().size());
        assertTrue(loaded.diagnostics().stream().anyMatch(d -> d.contains("Row 5:") && d.contains("duplicate barcode")));
        for (int row = 5; row <= 13; row++) {
            int expected = row;
            assertTrue(loaded.diagnostics().stream().anyMatch(d -> d.contains("Row " + expected + ":")),
                    "Missing diagnostic for worksheet row " + row);
        }
    }

    @Test // CAT-XLSX-005
    void missingSheetHeaderCorruptAndAllInvalidWorkbooksFail() throws Exception {
        assertThrows(IOException.class, () -> loader.load(workbook("wrong-sheet.xlsx",
                List.of(header(), product("1.00", "A", "A")), false)));
        assertThrows(IOException.class, () -> loader.load(workbook("missing-header.xlsx",
                List.of(cells("A", Cell.text("Product Barcode"), "B", Cell.text("Price")),
                        cells("A", Cell.text("A"), "B", Cell.number("1.00"))), true)));
        assertThrows(IOException.class, () -> loader.load(workbook("split-headers.xlsx",
                List.of(cells("A", Cell.text("Product Barcode")),
                        cells("B", Cell.text("Product Short Name")),
                        cells("C", Cell.text("Price")),
                        cells("A", Cell.text("code"), "B", Cell.text("Item"), "C", Cell.number("1.00"))), true)),
                "Required labels on different worksheet rows are not one header");
        Path corrupt = directory.resolve("corrupt.xlsx");
        Files.writeString(corrupt, "not a workbook");
        assertThrows(IOException.class, () -> loader.load(corrupt));
        CatalogLoadResult empty = loader.load(workbook("all-bad.xlsx", List.of(
                header(), product("-1", "Bad", "bad")), true));
        assertFalse(empty.usable());
        assertTrue(empty.products().isEmpty());
        assertFalse(empty.diagnostics().isEmpty());
    }

    @Test // CAT-XLSX-002, CAT-XLSX-003, CAT-XLSX-006, CAT-XLSX-007, CAT-XLSX-008
    void loadedBarcodeSurvivesCheckoutRestartCatalogReplacementAndExport() throws Exception {
        CatalogLoadResult loaded = loader.load(workbook("original.xlsx", List.of(
                header(), product("2.00", "Old name", "0032882058"),
                product("1.00", "Long", "0012345678901234567890")), true));
        Path db = directory.resolve("sales.db");
        PosRepository repository = new PosRepository(db);
        SaleService checkout = new SaleService(repository, loaded.products());
        assertFalse(checkout.scan("32882058"));
        assertTrue(checkout.scan("0032882058"));
        assertTrue(checkout.scan("0032882058"));
        assertTrue(checkout.scan("0012345678901234567890"));
        assertEquals("0032882058", repository.loadActive().get(0).barcode());
        assertEquals(2, checkout.lines().get(0).quantity());
        assertEquals(new BigDecimal("5.00"), checkout.totals().subtotal());
        assertEquals(new BigDecimal("0.45"), checkout.totals().gst());
        CompletedSale completed = checkout.complete("Cash");
        CatalogLoadResult replacement = loader.load(workbook("replacement.xlsx",
                List.of(header(), product("99.00", "New name", "0032882058")), true));
        SaleService newCheckout = new SaleService(new PosRepository(db), replacement.products());
        assertTrue(newCheckout.scan("0032882058"));
        CompletedSale historical = new PosRepository(db).getSale(completed.id()).orElseThrow();
        assertEquals(List.of("0032882058", "0012345678901234567890"),
                historical.lines().stream().map(SaleLine::barcode).toList());
        assertEquals("Old name", historical.lines().get(0).name());
        assertEquals(new BigDecimal("2.00"), historical.lines().get(0).unitPrice());
        assertEquals(2, historical.lines().get(0).quantity());
        assertTrue(ReceiptFormatter.receipt(historical).contains("Old name"));
        assertFalse(ReceiptFormatter.receipt(historical).contains("New name"));
        String csv = SalesReportCsv.format(new SalesSummary(LocalDateTime.now().plusDays(1),
                null, null, null, List.of()), List.of(historical));
        List<List<String>> rows = CsvTextParser.parse(csv);
        assertTrue(rows.stream().anyMatch(r -> r.get(1).equals("0032882058")));
        assertTrue(rows.stream().anyMatch(r -> r.get(1).equals("0012345678901234567890")));
        assertFalse(csv.contains("3.2882058E"));
    }
}
