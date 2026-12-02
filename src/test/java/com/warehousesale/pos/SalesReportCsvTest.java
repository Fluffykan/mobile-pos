package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** POS-ITEMREPORT-001 through POS-ITEMREPORT-008. */
class SalesReportCsvTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 12, 3, 15, 4, 31);
    private static final List<String> HEADER = List.of("Receipt Number", "Date", "Time",
            "Status", "Payment Method", "Item", "Unit Price", "Quantity", "Subtotal", "Tax", "Total");

    private static CompletedSale sale(String id, LocalDateTime at, String payment, SaleLine... lines) {
        BigDecimal subtotal = List.of(lines).stream().map(SaleLine::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal tax = subtotal.multiply(new BigDecimal("0.09")).setScale(2, RoundingMode.HALF_UP);
        return new CompletedSale(id, at, List.of(lines), subtotal, tax, subtotal.add(tax), payment);
    }

    private static List<List<String>> report(LocalDate from, LocalDate to, CompletedSale... sales) throws Exception {
        return CsvCatalogLoader.parse(SalesReportCsv.format(
                new SalesSummary(GENERATED, from, to, null, List.of()), List.of(sales)));
    }

    private static List<String> leftRow(List<List<String>> rows, String label) {
        return rows.stream().filter(r -> r.get(0).equals(label)).findFirst().orElseThrow();
    }

    @Test // POS-ITEMREPORT-002, POS-ITEMREPORT-004, POS-ITEMREPORT-008
    void emptyReportKeepsSideBySideHeadersAndZeroSummary() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 1);
        List<List<String>> rows = report(day, day);
        assertEquals("Sales Report 2026-12-01 to 2026-12-01", rows.get(0).get(0));
        assertEquals("TRANSACTIONS", rows.get(0).get(10));
        assertEquals(HEADER, rows.get(1).subList(10, 21));
        assertEquals("Generated At", rows.get(1).get(0));
        assertEquals("SUMMARY", rows.get(3).get(0));
        assertEquals("0", leftRow(rows, "Completed Orders").get(1));
        assertEquals("0", leftRow(rows, "Units Sold").get(1));
        for (String measure : List.of("Gross Subtotal", "Tax Collected", "Net Revenue", "Average Ticket")) {
            assertEquals("0.00", leftRow(rows, measure).get(1), measure);
        }
        assertEquals("DAY-BY-DAY BREAKDOWN", rows.get(12).get(0));
        assertEquals(List.of("Date", "Day", "Orders", "Tax", "Cash", "Card", "PayNow/QR", "Other", "Net Total"),
                rows.get(13).subList(0, 9));
        assertEquals("0", rows.get(14).get(2));
        int top = rows.indexOf(leftRow(rows, "TOP SELLING ITEMS"));
        assertEquals(List.of("Item", "Barcode", "Qty Sold", "Revenue", "GST", "Total"),
                rows.get(top + 1).subList(0, 6));
        assertTrue(rows.stream().skip(2).allMatch(r -> r.get(10).isEmpty()));
        assertTrue(rows.stream().skip(top + 2).allMatch(r -> r.get(1).isEmpty()));
        assertTrue(rows.stream().allMatch(r -> r.size() == 21));
    }

    @Test // POS-ITEMREPORT-002, POS-ITEMREPORT-003, POS-ITEMREPORT-004,
          // POS-ITEMREPORT-005, POS-ITEMREPORT-006, POS-ITEMREPORT-007
    void reportAggregatesLeftAndListsEachSavedItemByOldestTransaction() throws Exception {
        SaleLine firstApple = new SaleLine("0032882058", "Apple, \"red\"", new BigDecimal("1.00"), 2);
        SaleLine pear = new SaleLine("12345678901234567890", "Pear\nlarge", new BigDecimal("0.50"), 1);
        SaleLine laterApple = new SaleLine("0032882058", "New name", new BigDecimal("2.00"), 1);
        SaleLine suffix = new SaleLine("6970541709028B", "Tea", new BigDecimal("1.00"), 1);
        CompletedSale oldest = sale("old", LocalDateTime.of(2026, 12, 1, 8, 0), "Cash", firstApple, pear);
        CompletedSale newest = sale("new", LocalDateTime.of(2026, 12, 2, 9, 30),
                "Voucher,\n\"X\"", laterApple, suffix);
        List<List<String>> rows = report(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2), newest, oldest);

        assertEquals("2", leftRow(rows, "Completed Orders").get(1));
        assertEquals("5", leftRow(rows, "Units Sold").get(1));
        assertEquals("5.50", leftRow(rows, "Gross Subtotal").get(1));
        assertEquals("0.50", leftRow(rows, "Tax Collected").get(1));
        assertEquals("6.00", leftRow(rows, "Net Revenue").get(1));
        assertEquals("3.00", leftRow(rows, "Average Ticket").get(1));
        assertEquals(1, rows.stream().filter(r -> r.get(1).equals("0032882058")).count());
        List<String> apple = rows.stream().filter(r -> r.get(1).equals("0032882058")).findFirst().orElseThrow();
        assertEquals(List.of("Apple, \"red\"", "0032882058", "3", "4.00"), apple.subList(0, 4));
        assertTrue(rows.stream().anyMatch(r -> r.get(1).equals("12345678901234567890")));
        assertFalse(rows.stream().anyMatch(r -> r.get(1).matches("(?i).*e\\+[0-9]+.*")));
        int top = rows.indexOf(leftRow(rows, "TOP SELLING ITEMS"));
        BigDecimal itemTax = rows.stream().skip(top + 2)
                .filter(r -> !r.get(1).isEmpty() && r.get(2).matches("[0-9]+"))
                .map(r -> new BigDecimal(r.get(4))).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("0.50"), itemTax);

        assertEquals(List.of(oldest.receiptNumber(), "", newest.receiptNumber(), ""),
                rows.subList(2, 6).stream().map(r -> r.get(10)).toList());
        assertEquals(List.of("Apple, \"red\"", "Pear\nlarge", "New name", "Tea"),
                rows.subList(2, 6).stream().map(r -> r.get(15)).toList());
        assertEquals(List.of("1.00", "0.50", "2.00", "1.00"),
                rows.subList(2, 6).stream().map(r -> r.get(16)).toList());
        assertEquals(List.of("2", "1", "1", "1"),
                rows.subList(2, 6).stream().map(r -> r.get(17)).toList());
        assertEquals(List.of("2.50", "", "3.00", ""),
                rows.subList(2, 6).stream().map(r -> r.get(18)).toList());
        assertEquals(List.of("0.23", "", "0.27", ""),
                rows.subList(2, 6).stream().map(r -> r.get(19)).toList());
        assertEquals(List.of("2.73", "", "3.27", ""),
                rows.subList(2, 6).stream().map(r -> r.get(20)).toList());
        assertEquals(List.of("Completed", "Voucher,\n\"X\""), rows.get(4).subList(13, 15));
        assertEquals(List.of("", "", "", ""), rows.get(3).subList(10, 14));
        assertTrue(rows.stream().allMatch(r -> r.size() == 21));
    }

    @Test // POS-ITEMREPORT-001, POS-ITEMREPORT-006
    void openBoundFiltersSummaryAndTransactionGroupsTogether() throws Exception {
        CompletedSale included = sale("included", LocalDateTime.of(2026, 12, 2, 10, 0), "NETS",
                new SaleLine("B", "Included", new BigDecimal("1.00"), 1));
        CompletedSale excluded = sale("excluded", LocalDateTime.of(2026, 12, 3, 10, 0), "Cash",
                new SaleLine("A", "Excluded", new BigDecimal("9.00"), 1));
        List<List<String>> rows = report(null, LocalDate.of(2026, 12, 2), excluded, included);
        assertEquals("1", leftRow(rows, "Completed Orders").get(1));
        assertEquals("1.09", leftRow(rows, "Net Revenue").get(1));
        assertEquals(included.receiptNumber(), rows.get(2).get(10));
        assertTrue(rows.stream().skip(3).allMatch(r -> r.get(10).isEmpty()));
        assertFalse(rows.toString().contains("Excluded"));
        assertEquals("1.09", rows.stream().filter(r -> r.get(0).equals("2/12/2026"))
                .findFirst().orElseThrow().get(7));
    }

    @Test // POS-ITEMREPORT-006
    void equalCompletionTimesUseReceiptNumberTieBreak() throws Exception {
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 10, 0);
        SaleLine item = new SaleLine("001", "Item", new BigDecimal("1.00"), 1);
        CompletedSale later = new CompletedSale("a", at, List.of(item), new BigDecimal("1.00"),
                new BigDecimal("0.09"), new BigDecimal("1.09"), "Cash", "R-01122026-00000001");
        CompletedSale earlier = new CompletedSale("z", at, List.of(item), new BigDecimal("1.00"),
                new BigDecimal("0.09"), new BigDecimal("1.09"), "Cash", "R-01122026-00000000");
        List<List<String>> rows = report(null, null, later, earlier);
        assertEquals(List.of(earlier.receiptNumber(), later.receiptNumber()),
                rows.subList(2, 4).stream().map(r -> r.get(10)).toList());
    }
}
