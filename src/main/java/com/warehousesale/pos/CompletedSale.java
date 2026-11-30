package com.warehousesale.pos;
import java.math.BigDecimal; import java.time.LocalDateTime; import java.util.List;
public record CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total, String paymentMethod) {
    public CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total) {
        this(id, completedAt, lines, subtotal, gst, total, "Cash");
    }
}
