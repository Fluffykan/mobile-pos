package com.warehousesale.pos;
import java.time.LocalDate; import java.time.LocalDateTime; import java.util.List;
public record SalesSummary(LocalDateTime generatedAt, LocalDate from, LocalDate to,
                           StatsSnapshot totals, List<ItemRanking> items) { }
