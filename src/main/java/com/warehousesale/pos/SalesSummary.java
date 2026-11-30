package com.warehousesale.pos;
import java.time.LocalDateTime; import java.util.List;
public record SalesSummary(LocalDateTime generatedAt, StatsSnapshot totals, List<ItemRanking> items) { }
