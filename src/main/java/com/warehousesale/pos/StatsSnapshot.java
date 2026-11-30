package com.warehousesale.pos;
import java.math.BigDecimal;
public record StatsSnapshot(int transactionCount, BigDecimal subtotal, BigDecimal gst, BigDecimal total) { }
