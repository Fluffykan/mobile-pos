package com.warehousesale.pos;
import java.math.BigDecimal; import java.time.LocalDateTime; import java.util.List;
public record CompletedSale(String id, LocalDateTime completedAt, List<SaleLine> lines, BigDecimal subtotal, BigDecimal gst, BigDecimal total) { }
