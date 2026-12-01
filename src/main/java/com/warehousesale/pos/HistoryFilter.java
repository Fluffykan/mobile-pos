package com.warehousesale.pos;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Filters completed sales by receipt identifier and inclusive local dates. */
final class HistoryFilter {
    private HistoryFilter() {}

    static List<CompletedSale> apply(List<CompletedSale> sales, String receiptNumber, LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("The end date must be on or after the start date.");
        }
        String query = receiptNumber.trim().toLowerCase(Locale.ROOT);
        return sales.stream().filter(sale -> {
            LocalDate date = sale.completedAt().toLocalDate();
            return sale.receiptNumber().toLowerCase(Locale.ROOT).contains(query)
                    && (from == null || !date.isBefore(from))
                    && (to == null || !date.isAfter(to));
        }).toList();
    }
}
