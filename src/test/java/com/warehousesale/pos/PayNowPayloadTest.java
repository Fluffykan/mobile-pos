package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.image.Image;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.CleanupMode;

/** PAYNOW-004/006/007/009/010: decoded payment request rather than raw string shape. */
class PayNowPayloadTest {
    @TempDir(factory = PayNowTestTempDirFactory.class, cleanup = CleanupMode.NEVER) Path directory;

    @Test // PAYNOW-003, PAYNOW-004, PAYNOW-006, PAYNOW-009
    void paynowPayloadUsesSavedUenTotalAndFullReceiptReference() {
        Path db = directory.resolve("payload.db");
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale sale = repo.complete(List.of(
                new SaleLine("0001", "Low price", new BigDecimal("0.03"), 2),
                new SaleLine("A2", "Other", new BigDecimal("1.20"), 1)), "Paynow QR");
        assertEquals(new BigDecimal("1.37"), sale.total());

        repo.saveSetting("paynow_uen", "12345678A");
        CompletedSale saved = new PosRepository(db).getSale(sale.id()).orElseThrow();
        String payload = PayNowQr.payload(saved).orElseThrow();
        Map<String, String> top = fields(payload.substring(0, payload.length() - 8));
        Map<String, String> merchant = fields(top.get("26"));
        Map<String, String> additional = fields(top.get("62"));

        assertEquals("SG.PAYNOW", merchant.get("00"));
        assertEquals("2", merchant.get("01"));
        assertEquals("201912345Z", merchant.get("02"));
        assertEquals("SGD", currencyName(top.get("53")));
        assertEquals("1.37", top.get("54"));
        assertEquals(sale.receiptNumber(), additional.get("01"));
        assertEquals(19, additional.get("01").length());
        assertEquals("Paynow QR", saved.paymentMethod());
        assertEquals(payload, PayNowQr.payload(saved).orElseThrow());
        assertEquals(0x29B1, crc16("123456789".getBytes(StandardCharsets.US_ASCII)));
        assertTrue(payload.endsWith(String.format("%04X", crc16(payload.substring(0, payload.length() - 4)
                .getBytes(StandardCharsets.UTF_8)))));
    }

    @Test // PAYNOW-004, PAYNOW-006, PAYNOW-007, PAYNOW-008
    void otherSavedPaymentMethodsHaveNoPayloadOrImageEvenWithUen() {
        PosRepository repo = new PosRepository(directory.resolve("other-methods.db"));
        repo.saveSetting("paynow_uen", "201912345Z");
        repo.addPaymentMethod("Paynow QR card");
        for (String method : List.of("Cash", "NETS", "Paynow QR card")) {
            CompletedSale saved = repo.complete(List.of(
                    new SaleLine(method, "Item", new BigDecimal("1.00"), 1)), method);
            assertEquals("201912345Z", saved.paynowUen());
            assertTrue(PayNowQr.payload(saved).isEmpty(), method);
            assertThrows(IllegalArgumentException.class, () -> PayNowQr.image(saved, 300), method);
        }
    }

    @Test // PAYNOW-004, PAYNOW-006
    void savedMethodMatchIgnoresCaseAndSurvivesMethodRemoval() {
        PosRepository repo = new PosRepository(directory.resolve("case-method.db"));
        repo.deletePaymentMethod("Paynow QR");
        repo.addPaymentMethod("pAyNoW qR");
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale sale = repo.complete(List.of(
                new SaleLine("A", "Item", new BigDecimal("1.00"), 1)), "PAYNOW QR");
        repo.deletePaymentMethod("pAyNoW qR");
        repo.saveSetting("paynow_uen", "12345678A");
        CompletedSale saved = repo.getSale(sale.id()).orElseThrow();
        assertEquals("pAyNoW qR", saved.paymentMethod());
        assertTrue(repo.listPaymentMethods().stream().noneMatch(s -> s.equalsIgnoreCase("Paynow QR")));
        String payload = PayNowQr.payload(saved).orElseThrow();
        assertEquals("201912345Z", fields(fields(payload.substring(0, payload.length() - 8)).get("26")).get("02"));
    }

    @Test // PAYNOW-007, PAYNOW-006
    void missingUenAndZeroPayableTotalDoNotGeneratePayload() {
        PosRepository repo = new PosRepository(directory.resolve("ineligible.db"));
        CompletedSale withoutUen = repo.complete(List.of(
                new SaleLine("A", "Item", new BigDecimal("1.00"), 1)), "Paynow QR");
        assertTrue(PayNowQr.payload(withoutUen).isEmpty());
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale free = repo.complete(List.of(
                new SaleLine("B", "Complimentary", new BigDecimal("0.00"), 1)), "Paynow QR");
        assertEquals(new BigDecimal("0.00"), free.total());
        assertTrue(PayNowQr.payload(free).isEmpty());
        assertEquals(2, repo.listSales().size());
    }

    @Test // PAYNOW-004, PAYNOW-010
    void unusableSavedReceiptReferenceReportsGenerationFailureWithoutChangingSale() throws Exception {
        Path db = directory.resolve("bad-reference.db");
        PosRepository repo = new PosRepository(db);
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale sale = repo.complete(List.of(
                new SaleLine("A", "Item", new BigDecimal("1.00"), 1)), "Paynow QR");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE sales SET receipt_number='' WHERE id=?")) {
            update.setString(1, sale.id());
            update.executeUpdate();
        }
        CompletedSale broken = repo.getSale(sale.id()).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> PayNowQr.payload(broken));
        assertEquals("201912345Z", repo.getSale(sale.id()).orElseThrow().paynowUen());
        assertEquals(1, repo.listSales().size());
    }

    @Test // PAYNOW-004, PAYNOW-005
    void renderedQrDecodesBackToCompleteSavedPaymentRequest() throws Exception {
        PosRepository repo = new PosRepository(directory.resolve("scan-qr.db"));
        repo.saveSetting("paynow_uen", "201912345Z");
        CompletedSale sale = repo.complete(List.of(
                new SaleLine("A", "Item", new BigDecimal("42.50"), 1)), "Paynow QR");
        CompletedSale saved = repo.getSale(sale.id()).orElseThrow();
        for (int side : List.of(120, 300)) {
            Image image = PayNowQr.image(saved, side);
            assertEquals(side, image.getWidth());
            assertEquals(side, image.getHeight());
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = image.getPixelReader().getArgb(x, y);
                }
            }
            for (int x = 0; x < width; x++) {
                assertEquals(0xffffffff, pixels[x], "Top quiet margin must be clear");
                assertEquals(0xffffffff, pixels[(height - 1) * width + x], "Bottom quiet margin must be clear");
            }
            for (int y = 0; y < height; y++) {
                assertEquals(0xffffffff, pixels[y * width], "Left quiet margin must be clear");
                assertEquals(0xffffffff, pixels[y * width + width - 1], "Right quiet margin must be clear");
            }
            String decoded = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(width, height, pixels)))).getText();
            assertEquals(PayNowQr.payload(saved).orElseThrow(), decoded);
            Map<String, String> top = fields(decoded.substring(0, decoded.length() - 8));
            assertEquals("201912345Z", fields(top.get("26")).get("02"));
            assertEquals("46.33", top.get("54"));
            assertEquals(saved.receiptNumber(), fields(top.get("62")).get("01"));
        }
    }

    @Test // PAYNOW-005, PAYNOW-010
    void printedQrFitsNarrowAndWidePrintableAreasOrReportsTooSmall() {
        assertEquals(120, PosApplication.printedQrSide(136, 400));
        assertEquals(164, PosApplication.printedQrSide(500, 180));
        assertEquals(384, PosApplication.printedQrSide(500, 400));
        assertThrows(IllegalArgumentException.class, () -> PosApplication.printedQrSide(135, 400));
        assertThrows(IllegalArgumentException.class, () -> PosApplication.printedQrSide(400, 135));
    }

    private static Map<String, String> fields(String tlv) {
        Map<String, String> result = new HashMap<>();
        int offset = 0;
        while (offset < tlv.length()) {
            assertTrue(offset + 4 <= tlv.length(), "Truncated TLV header");
            String id = tlv.substring(offset, offset + 2);
            int size = Integer.parseInt(tlv.substring(offset + 2, offset + 4));
            offset += 4;
            assertTrue(offset + size <= tlv.length(), "Truncated TLV field " + id);
            assertNull(result.put(id, tlv.substring(offset, offset + size)), "Duplicate TLV field " + id);
            offset += size;
        }
        return result;
    }

    private static String currencyName(String numericCode) {
        assertEquals("702", numericCode, "ISO 4217 numeric code for SGD");
        return "SGD";
    }

    private static int crc16(byte[] bytes) {
        int crc = 0xFFFF;
        for (byte value : bytes) {
            crc ^= (value & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return crc;
    }
}
