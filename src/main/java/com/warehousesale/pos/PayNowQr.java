package com.warehousesale.pos;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import javafx.scene.image.WritableImage;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Builds an offline EMVCo PayNow UEN payment payload and its local QR image. */
public final class PayNowQr {
    private PayNowQr() {}

    public static String validateUen(String raw) {
        if (raw == null) throw new IllegalArgumentException("Enter a Singapore UEN, or leave it blank to disable PayNow QR.");
        String value = raw.strip().toUpperCase(Locale.ROOT);
        // Singapore UEN forms: business (8 digits + check letter), local entity
        // (year + 5 digits + check letter), and foreign entity (T/S + 9 chars).
        // PayNow Corporate registrations may append a three-character bank code.
        if (!value.matches("(?:[0-9]{8}[A-Z]|[0-9]{4}[0-9]{5}[A-Z]|[TS][0-9]{2}[A-Z]{2}[0-9]{4}[A-Z])(?:[A-Z0-9]{3})?"))
            throw new IllegalArgumentException("Enter a valid Singapore UEN (for example 201912345Z), optionally followed by a 3-character bank suffix. The app cannot verify bank registration.");
        return value;
    }

    public static Optional<String> payload(CompletedSale sale) {
        if (!isPayNowSale(sale)) return Optional.empty();
        if (sale.paynowUen() == null || sale.paynowUen().isBlank() || sale.total().signum() <= 0) return Optional.empty();
        String uen = validateUen(sale.paynowUen());
        if (sale.receiptNumber() == null || !sale.receiptNumber().matches("R-[0-9]{8}-[0-9]{8}"))
            throw new IllegalArgumentException("This receipt has no usable PayNow payment reference.");
        String account = tlv("00", "SG.PAYNOW") + tlv("01", "2") + tlv("02", uen) + tlv("03", "0");
        String additional = tlv("01", sale.receiptNumber());
        String body = tlv("00", "01") + tlv("01", "12") + tlv("26", account)
                + tlv("52", "0000") + tlv("53", "702") + tlv("54", sale.total().setScale(2).toPlainString())
                + tlv("58", "SG") + tlv("59", "PAYNOW") + tlv("60", "Singapore")
                + tlv("62", additional) + "6304";
        return Optional.of(body + crc(body));
    }

    /** QR eligibility is based on the payment method saved with this completed sale. */
    public static boolean isPayNowSale(CompletedSale sale) {
        return sale != null && sale.paymentMethod() != null
                && sale.paymentMethod().equalsIgnoreCase("Paynow QR");
    }

    public static WritableImage image(String payload, int size) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 4);
        BitMatrix matrix = new MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints);
        WritableImage image = new WritableImage(size, size);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++)
            image.getPixelWriter().setArgb(x, y, matrix.get(x, y) ? 0xff000000 : 0xffffffff);
        return image;
    }

    public static WritableImage image(CompletedSale sale, int size) throws Exception {
        String payload = payload(sale).orElseThrow(() -> new IllegalArgumentException("No PayNow QR is due for this receipt."));
        return image(payload, size);
    }

    private static String tlv(String id, String value) {
        int length = value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (length > 99) throw new IllegalArgumentException("PayNow QR field is too long.");
        return id + String.format(Locale.ROOT, "%02d", length) + value;
    }

    private static String crc(String input) {
        int crc = 0xffff;
        for (byte b : input.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
            crc ^= (b & 0xff) << 8;
            for (int i = 0; i < 8; i++) crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
            crc &= 0xffff;
        }
        return String.format(Locale.ROOT, "%04X", crc);
    }
}
