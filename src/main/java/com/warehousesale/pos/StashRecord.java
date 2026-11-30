package com.warehousesale.pos;
import java.math.BigDecimal; import java.time.LocalDateTime;
public record StashRecord(String id, LocalDateTime createdAt, int itemCount, BigDecimal total) { }
