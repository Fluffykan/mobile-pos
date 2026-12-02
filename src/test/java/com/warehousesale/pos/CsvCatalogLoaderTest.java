package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contract: POS-CAT-002, POS-CAT-003, POS-CAT-004, POS-CAT-005. */
class CsvCatalogLoaderTest {
    @TempDir Path directory;
    private final CsvCatalogLoader loader = new CsvCatalogLoader();

    private Path csv(String contents) throws IOException {
        Path file = directory.resolve("products.csv");
        Files.writeString(file, contents, StandardCharsets.UTF_8);
        return file;
    }

    @Test // POS-CAT-002, POS-CAT-003
    void importsByHeaderNameAndPreservesQuotedNamesAndTextBarcodes() throws IOException {
        Path file = csv("SKU,Barcode,Taxable,Name,Price,Stock,Category\n"
                + "A1,030985021004,no,\"Cream, large\",3.20,5,Face\n"
                + "A2,6970541709028B,yes,\"Say \"\"hello\"\"\",0.05,2,Other\n");

        CatalogLoadResult loaded = loader.load(file);

        assertEquals(file, loaded.source());
        assertTrue(loaded.usable());
        assertEquals(2, loaded.products().size());
        assertEquals("Cream, large", loaded.products().get("030985021004").name());
        assertEquals(new BigDecimal("3.20"), loaded.products().get("030985021004").price());
        assertEquals("Say \"hello\"", loaded.products().get("6970541709028B").name());
        assertFalse(loaded.products().containsKey("Barcode"), "The header must not become a product");
        assertTrue(loaded.diagnostics().isEmpty());
    }

    @Test // POS-CAT-005
    void skipsBadRequiredValuesAndLaterDuplicateButRetainsValidRows() throws IOException {
        CatalogLoadResult loaded = loader.load(csv("Name,Price,Barcode\n"
                + "First,1.25,001A\n"
                + ",2.00,missing-name\n"
                + "Missing barcode,2.00,\n"
                + "Missing price,,missing-price\n"
                + "Malformed price,nope,bad-price\n"
                + "Negative,-0.01,negative\n"
                + "Overprecision,1.001,precision\n"
                + "Later,9.00,001A\n"
                + "Last,0,last\n"));

        assertEquals(2, loaded.products().size());
        assertEquals("First", loaded.products().get("001A").name(), "First usable barcode wins");
        assertEquals(new BigDecimal("0.00"), loaded.products().get("last").price());
        assertEquals(7, loaded.diagnostics().size());
        for (int record = 3; record <= 9; record++) {
            int current = record;
            assertTrue(loaded.diagnostics().stream().anyMatch(d -> d.contains("Record " + current + ":")),
                    "Missing diagnostic for record " + record);
        }
        assertTrue(loaded.diagnostics().stream().anyMatch(d -> d.toLowerCase().contains("duplicate")));
        assertTrue(loaded.diagnostics().stream().anyMatch(d -> d.toLowerCase().contains("price")));
    }

    @Test // POS-CAT-004, POS-CAT-005
    void missingHeaderMalformedCsvAndMissingFileFailAndEmptyCatalogIsUnusable() throws IOException {
        assertThrows(IOException.class, () -> loader.load(csv("Name,Price,SKU\nX,1.00,ABC\n")));
        assertThrows(IOException.class, () -> loader.load(csv("Name,Price,Barcode\n\"Unclosed,1.00,abc\n")));
        assertThrows(IOException.class, () -> loader.load(directory.resolve("absent.csv")));

        CatalogLoadResult empty = loader.load(csv("Name,Price,Barcode\nBad,-1.00,bad\n"));
        assertFalse(empty.usable());
        assertTrue(empty.products().isEmpty());
        assertEquals(1, empty.diagnostics().size());
    }

    @Test // POS-CAT-002, POS-CAT-003
    void importsWindowsEncodedCsvAndUtf8Bom() throws IOException {
        Path legacy = directory.resolve("legacy.csv");
        Files.writeString(legacy, "Name,Price,Barcode\nGullon Zero\u00a0Choc Chip,33,001A\n",
                Charset.forName("windows-1252"));
        assertEquals("Gullon Zero\u00a0Choc Chip", loader.load(legacy).products().get("001A").name());

        Path bom = csv("\uFEFFName,Price,Barcode\nTest,1.00,002B\n");
        assertEquals("Test", loader.load(bom).products().get("002B").name());
    }

    @Test // POS-CAT-002, POS-CAT-003
    void importsTemplateShapeWithoutExternalFixture() throws IOException {
        CatalogLoadResult loaded = loader.load(csv("Name,Price,Barcode,SKU,Category,Stock,Taxable\n"
                + "Anusol Natural Cream 30g,33.00,5010724539316,A1,Health,5,yes\n"
                + "Gullon Zero\u00a0Choc Chip 75g,2.50,8410376064070,A2,Food,8,no\n"));
        assertTrue(loaded.usable());
        assertEquals("Anusol Natural Cream 30g", loaded.products().get("5010724539316").name());
        assertEquals("Gullon Zero\u00a0Choc Chip 75g", loaded.products().get("8410376064070").name());
    }
}
