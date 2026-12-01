package com.warehousesale.pos;
import java.math.BigDecimal; import java.time.LocalDateTime; import java.util.List;
public record CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total, String paymentMethod, String receiptNumber, String paynowUen) {
    public CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total, String paymentMethod, String receiptNumber) {
        this(id, completedAt, lines, subtotal, gst, total, paymentMethod, receiptNumber, null);
    }
    public CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total, String paymentMethod) {
        this(id, completedAt, lines, subtotal, gst, total, paymentMethod,
                "R-" + completedAt.format(java.time.format.DateTimeFormatter.ofPattern("ddMMyyyy"))
                        + "-" + String.format(java.util.Locale.ROOT, "%08d", Integer.toUnsignedLong(id.hashCode()) % 100_000_000L), null);
    }
    public CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total) {
        this(id, completedAt, lines, subtotal, gst, total, "Cash");
    }
}
