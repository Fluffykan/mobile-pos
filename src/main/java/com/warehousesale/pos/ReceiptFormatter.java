package com.warehousesale.pos;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

public final class ReceiptFormatter {
    private static final int RECEIPT_WIDTH = 32;
    private static final String RULE = "-".repeat(RECEIPT_WIDTH);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private ReceiptFormatter() {}

    public static String receipt(CompletedSale sale) {
        return receipt(sale, "", "");
    }

    public static String receipt(CompletedSale sale, String companyName, String gstRegistrationNumber) {
        return formatTransaction("Receipt", sale.receiptNumber(), sale.completedAt(), sale.lines(),
                new SaleTotals(sale.subtotal(), sale.gst(), sale.total()), sale.paymentMethod(), companyName, gstRegistrationNumber);
    }

    public static String stashPreview(StashRecord stash, List<SaleLine> lines) {
        return formatTransaction("Stash", stash.id(), stash.createdAt(), lines, SaleTotals.from(lines), null, "", "");
    }

    static String formatDateTime(LocalDateTime date) {
        return DATE.format(date);
    }

    private static String formatTransaction(String label, String id, LocalDateTime date,
                                            List<SaleLine> lines, SaleTotals totals, String paymentMethod,
                                            String companyName, String gstRegistrationNumber) {
        StringBuilder out = new StringBuilder();
        String number = label.equals("Stash") ? "S#" + id.substring(0, Math.min(8, id.length())).toUpperCase(Locale.ROOT) : id;
        String timestamp = formatDateTime(date);
        if (companyName != null && !companyName.isBlank()) appendName(out, companyName);
        if (gstRegistrationNumber != null && !gstRegistrationNumber.isBlank()) appendName(out, gstRegistrationNumber);
        out.append(RULE).append('\n');
        if(label.equals("Stash")) out.append(number).append(" ".repeat(RECEIPT_WIDTH - number.length() - timestamp.length()))
                .append(timestamp).append('\n');
        else out.append(number).append('\n').append(timestamp).append('\n');
        out.append(RULE).append('\n');

        for (SaleLine line : lines) {
            appendName(out, line.name());
            appendAmount(out, "  " + line.quantity() + " x " + currency(line.unitPrice()), currency(line.lineTotal()));
            out.append('\n');
        }

        out.append(RULE).append('\n');
        appendAmount(out, "Subtotal", currency(totals.subtotal()));
        appendAmount(out, "GST (9%)", currency(totals.gst()));
        out.append(RULE).append('\n');
        appendAmount(out, "TOTAL", currency(totals.total()));
        if (paymentMethod != null) appendPaymentMethod(out, paymentMethod);
        out.append(RULE).append('\n');
        return out.toString();
    }

    private static void appendPaymentMethod(StringBuilder out, String method) {
        String label = "Payment: " + method;
        while (label.length() > RECEIPT_WIDTH) {
            int end = label.lastIndexOf(' ', RECEIPT_WIDTH);
            if (end <= 0) end = RECEIPT_WIDTH;
            out.append(label, 0, end).append('\n');
            label = label.substring(end).stripLeading();
        }
        out.append(label).append('\n');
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
        StringBuilder b = new StringBuilder(RULE).append('\n');
        b.append("SALES SUMMARY").append('\n');
        b.append("Generated ").append(formatDateTime(s.generatedAt())).append('\n');
        b.append("From: ").append(periodDate(s.from())).append('\n');
        b.append("To:   ").append(periodDate(s.to())).append('\n');
        b.append(RULE).append('\n');
        appendAmount(b,"Transactions",Integer.toString(s.totals().transactionCount()));
        b.append("Items sold").append('\n');
        for (ItemRanking i : s.items()) {
            appendName(b,i.name());
            appendAmount(b,"  qty "+i.quantity(),currency(i.revenue()));
            b.append('\n');
        }
        b.append(RULE).append('\n');
        appendAmount(b,"Subtotal",currency(s.totals().subtotal()));
        appendAmount(b,"GST (9%)",currency(s.totals().gst()));
        b.append(RULE).append('\n');
        appendAmount(b,"TOTAL",currency(s.totals().total()));
        b.append(RULE).append('\n');
        return b.toString();
    }

    private static String periodDate(LocalDate date) {
        return date == null ? "All dates" : date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }
}
