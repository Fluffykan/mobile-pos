package com.warehousesale.pos;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class ReceiptFormatter {
    private static final int RECEIPT_WIDTH = 32;
    private static final String RULE = "-".repeat(RECEIPT_WIDTH);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy  h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter SUMMARY_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private ReceiptFormatter() {}

    public static String receipt(CompletedSale sale) {
        StringBuilder out = new StringBuilder();
        String reference = sale.id().substring(0, Math.min(8, sale.id().length())).toUpperCase(Locale.ROOT);
        out.append(RULE).append('\n');
        out.append("Receipt: ").append(reference).append('\n');
        out.append(DATE.format(sale.completedAt())).append('\n');
        out.append(RULE).append('\n');

        for (SaleLine line : sale.lines()) {
            appendName(out, line.name());
            appendAmount(out, "  " + line.quantity() + " x " + currency(line.unitPrice()), currency(line.lineTotal()));
            out.append('\n');
        }

        out.append(RULE).append('\n');
        appendAmount(out, "Subtotal", currency(sale.subtotal()));
        appendAmount(out, "GST (9%)", currency(sale.gst()));
        out.append(RULE).append('\n');
        appendAmount(out, "TOTAL", currency(sale.total()));
        out.append(RULE).append('\n');
        return out.toString();
    }

    private static void appendName(StringBuilder out, String name) {
        String remaining = name.strip();
        while (remaining.length() > RECEIPT_WIDTH) {
            int breakAt = remaining.lastIndexOf(' ', RECEIPT_WIDTH);
            if (breakAt <= 0) breakAt = RECEIPT_WIDTH;
            out.append(remaining, 0, breakAt).append('\n');
            remaining = remaining.substring(breakAt).stripLeading();
        }
        out.append(remaining).append('\n');
    }

    private static void appendAmount(StringBuilder out, String label, String amount) {
        int spaces = RECEIPT_WIDTH - label.length() - amount.length();
        if (spaces < 1) {
            out.append(label).append('\n');
            spaces = RECEIPT_WIDTH - amount.length();
            label = "";
        }
        out.append(label).append(" ".repeat(Math.max(1, spaces))).append(amount).append('\n');
    }

    private static String currency(BigDecimal amount) {
        return "$" + amount.setScale(2).toPlainString();
    }

    public static String summary(SalesSummary s) {
        StringBuilder b = new StringBuilder("CUMULATIVE SALES SUMMARY\nGenerated ").append(SUMMARY_DATE.format(s.generatedAt()))
                .append("\nTransactions: ").append(s.totals().transactionCount())
                .append("\nSubtotal: ").append(m(s.totals().subtotal()))
                .append("\nGST: ").append(m(s.totals().gst()))
                .append("\nTotal: ").append(m(s.totals().total())).append("\n\nItems sold\n");
        for (ItemRanking i : s.items()) b.append(i.barcode()).append("  ").append(i.name()).append("  qty ").append(i.quantity()).append("\n");
        return b.toString();
    }

    private static String m(BigDecimal n) { return n.setScale(2).toPlainString(); }
}
