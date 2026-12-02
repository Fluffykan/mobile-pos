package com.warehousesale.pos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** Spreadsheet report built entirely from saved, completed transactions. */
public final class SalesReportCsv {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d/M/yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH);
    private static final int WIDTH = 21;

    private SalesReportCsv() { }

    public static String format(SalesSummary summary, List<CompletedSale> allSales) {
        List<CompletedSale> sales = allSales.stream()
                .filter(s -> !s.completedAt().isAfter(summary.generatedAt()))
                .filter(s -> summary.from() == null || !s.completedAt().toLocalDate().isBefore(summary.from()))
                .filter(s -> summary.to() == null || !s.completedAt().toLocalDate().isAfter(summary.to()))
                .sorted(Comparator.comparing(CompletedSale::completedAt).thenComparing(CompletedSale::receiptNumber))
                .toList();
        StringBuilder out = new StringBuilder();
        StringBuilder transactions = new StringBuilder();
        row(out, "Sales Report " + titleDate(summary.from()) + " to " + titleDate(summary.to()));
        row(out, "Generated At", summary.generatedAt().toLocalDate().format(DATE), summary.generatedAt().format(TIME));
        rightRow(transactions, "TRANSACTIONS");
        rightRow(transactions, "Receipt Number","Date","Time","Status","Payment Method","Item","Unit Price","Quantity","Subtotal","Tax","Total");
        blank(out);

        BigDecimal subtotal = sum(sales, CompletedSale::subtotal);
        BigDecimal tax = sum(sales, CompletedSale::gst);
        BigDecimal total = sum(sales, CompletedSale::total);
        int units = sales.stream().flatMap(s -> s.lines().stream()).mapToInt(SaleLine::quantity).sum();
        row(out, "SUMMARY", "VALUE");
        row(out, "Completed Orders", Integer.toString(sales.size()));
        row(out, "Units Sold", Integer.toString(units));
        row(out, "Gross Subtotal", money(subtotal));
        row(out, "Tax Collected", money(tax));
        row(out, "Net Revenue", money(total));
        row(out, "Average Ticket", money(sales.isEmpty() ? BigDecimal.ZERO
                : total.divide(BigDecimal.valueOf(sales.size()), 2, RoundingMode.HALF_UP)));
        row(out, "Refunded/Voided Orders", "0");
        blank(out);

        row(out, "DAY-BY-DAY BREAKDOWN");
        row(out, "Date", "Day", "Orders", "Tax", "Cash", "Card", "PayNow/QR", "Other", "Net Total");
        Map<LocalDate, List<CompletedSale>> byDay = sales.stream()
                .collect(Collectors.groupingBy(s -> s.completedAt().toLocalDate()));
        boolean bounded = summary.from() != null && summary.to() != null;
        LocalDate first = bounded ? summary.from()
                : sales.isEmpty() ? null : sales.get(0).completedAt().toLocalDate();
        LocalDate last = bounded ? summary.to()
                : sales.isEmpty() ? null : sales.get(sales.size() - 1).completedAt().toLocalDate();
        if (first != null && last != null) {
            for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
                List<CompletedSale> daily = byDay.getOrDefault(date, List.of());
                row(out, date.format(DATE), date.format(DAY), Integer.toString(daily.size()),
                        money(sum(daily, CompletedSale::gst)), money(payment(daily, "Cash")),
                        money(payment(daily, "Card")), money(payment(daily, "PayNow/QR")),
                        money(payment(daily, "Other")), money(sum(daily, CompletedSale::total)));
            }
        }
        blank(out);

        row(out, "TOP SELLING ITEMS");
        row(out, "Item", "Barcode", "Qty Sold", "Revenue", "GST", "Total");
        Map<String,BigDecimal> itemGst=allocatedItemGst(sales);
        Map<ItemKey, List<SaleLine>> grouped = sales.stream().flatMap(s -> s.lines().stream())
                .collect(Collectors.groupingBy(l -> new ItemKey(l.barcode()),
                        LinkedHashMap::new, Collectors.toList()));
        grouped.entrySet().stream()
                .sorted(Comparator.<Map.Entry<ItemKey, List<SaleLine>>>comparingInt(e ->
                        e.getValue().stream().mapToInt(SaleLine::quantity).sum()).reversed()
                        .thenComparing(e -> e.getKey().barcode()))
                .forEach(e -> {
                    BigDecimal revenue=e.getValue().stream().map(SaleLine::lineTotal)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal gstForItem=itemGst.getOrDefault(e.getKey().barcode(),BigDecimal.ZERO);
                    row(out, e.getValue().get(0).name(), e.getKey().barcode(),
                            Integer.toString(e.getValue().stream().mapToInt(SaleLine::quantity).sum()),
                            money(revenue),money(gstForItem),money(revenue.add(gstForItem)));
                });
        blank(out);

        for (CompletedSale sale : sales) {
            for (int i=0; i<sale.lines().size(); i++) {
                SaleLine line=sale.lines().get(i);
                String[] item = {line.name(), money(line.unitPrice()), Integer.toString(line.quantity())};
                if (i==0) rightRow(transactions,sale.receiptNumber(),
                        sale.completedAt().toLocalDate().format(DATE),sale.completedAt().format(TIME),
                        "Completed",sale.paymentMethod(),item[0],item[1],item[2],money(sale.subtotal()),money(sale.gst()),money(sale.total()));
                else rightRow(transactions,"","","","","",item[0],item[1],item[2],"","","");
            }
        }
        return mergeColumns(out.toString(),transactions.toString());
    }

    public static String suggestedFileName(LocalDate from, LocalDate to) {
        return "sales-report-" + fileDate(from) + "-to-" + fileDate(to) + ".csv";
    }

    private static String fileDate(LocalDate date) { return date == null ? "all" : date.toString(); }
    private static String titleDate(LocalDate date) { return date == null ? "All dates" : date.toString(); }
    private static String money(BigDecimal amount) { return amount.setScale(2, RoundingMode.HALF_UP).toPlainString(); }
    private static BigDecimal sum(List<CompletedSale> sales, java.util.function.Function<CompletedSale, BigDecimal> value) {
        return sales.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    private static BigDecimal payment(List<CompletedSale> sales, String bucket) {
        return sales.stream().filter(s -> paymentBucket(s.paymentMethod()).equals(bucket))
                .map(CompletedSale::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    private static String paymentBucket(String name) {
        String normalized = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
        if (normalized.equals("cash")) return "Cash";
        if (normalized.equals("credit/debit card") || normalized.equals("card")) return "Card";
        if (normalized.equals("paynow qr") || normalized.equals("paynow/qr")) return "PayNow/QR";
        return "Other";
    }
    private static Map<String,BigDecimal> allocatedItemGst(List<CompletedSale> sales) {
        Map<String,BigDecimal> totals=new LinkedHashMap<>();
        for(CompletedSale sale:sales) {
            long cents=sale.gst().movePointRight(2).longValueExact();
            if(cents==0||sale.subtotal().signum()==0||sale.lines().isEmpty())continue;
            List<TaxShare> shares=new ArrayList<>();long allocated=0;
            for(SaleLine line:sale.lines()) {
                BigDecimal exact=BigDecimal.valueOf(cents).multiply(line.lineTotal())
                        .divide(sale.subtotal(),20,RoundingMode.HALF_UP);
                long floor=exact.setScale(0,RoundingMode.DOWN).longValueExact();
                shares.add(new TaxShare(line.barcode(),floor,exact.subtract(BigDecimal.valueOf(floor))));
                allocated+=floor;
            }
            shares.sort(Comparator.comparing(TaxShare::remainder).reversed().thenComparing(TaxShare::barcode));
            for(long extra=cents-allocated;extra>0;extra--)shares.get((int)((extra-1)%shares.size())).cents++;
            for(TaxShare share:shares)totals.merge(share.barcode,BigDecimal.valueOf(share.cents,2),BigDecimal::add);
        }
        return totals;
    }
    private static final class TaxShare {
        final String barcode;long cents;final BigDecimal remainder;
        TaxShare(String barcode,long cents,BigDecimal remainder){this.barcode=barcode;this.cents=cents;this.remainder=remainder;}
        String barcode(){return barcode;}BigDecimal remainder(){return remainder;}
    }
    private static void blank(StringBuilder out) { row(out); }
    private static void rightRow(StringBuilder out, String... fields) {
        append(out,Arrays.asList(fields));
    }
    private static String mergeColumns(String leftCsv,String rightCsv) {
        try {
            List<List<String>> left=CsvCatalogLoader.parse(leftCsv), right=CsvCatalogLoader.parse(rightCsv);
            StringBuilder merged=new StringBuilder();
            for(int r=0;r<Math.max(left.size(),right.size());r++) {
                List<String> cells=new ArrayList<>();
                List<String> l=r<left.size()?left.get(r):List.of();
                for(int c=0;c<10;c++)cells.add(c<l.size()?l.get(c):"");
                if(r<right.size())cells.addAll(right.get(r));
                while(cells.size()<WIDTH)cells.add("");
                append(merged,cells);
            }
            return merged.toString();
        } catch(java.io.IOException e) { throw new IllegalStateException("Could not compose sales report CSV",e); }
    }
    private static void row(StringBuilder out, String... fields) {
        List<String> cells = new ArrayList<>(List.of(fields));
        while (cells.size() < WIDTH) cells.add("");
        append(out,cells);
    }
    private static void append(StringBuilder out,List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) out.append(',');
            String value = cells.get(i);
            if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                out.append('"').append(value.replace("\"", "\"\"")).append('"');
            } else out.append(value);
        }
        out.append("\r\n");
    }
    private record ItemKey(String barcode) { }
}
