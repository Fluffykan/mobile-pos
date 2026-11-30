package com.warehousesale.pos;
import java.math.BigDecimal;
public record RangeStatistics(StatsSnapshot totals, BigDecimal averagePerDay, int days) { }
