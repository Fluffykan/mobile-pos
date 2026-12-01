package com.warehousesale.pos;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class SalesReportCsvTest {
    private static final LocalDateTime GENERATED = LocalDateTime.of(2026, 12, 3, 15, 4, 31);

    private static CompletedSale sale(String id, int day, String payment, String name, String sku, int quantity) {
        SaleLine line = new SaleLine("000" + id, name, new BigDecimal("1.00"), quantity, sku);
        BigDecimal subtotal = line.lineTotal();
        BigDecimal tax = subtotal.multiply(new BigDecimal("0.09")).setScale(2);
        return new CompletedSale(id, LocalDateTime.of(2026, 12, day, 10, 30), List.of(line),
                subtotal, tax, subtotal.add(tax), payment);
    }

    @Test
    void boundedEmptyRangeMatchesSampleSectionsAndIncludesZeroDays() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 1);
        String csv = SalesReportCsv.format(new SalesSummary(GENERATED, day, day,
                null, List.of()), List.of());
        List<List<String>> rows = CsvCatalogLoader.parse(csv);
        assertEquals("Sales Report 2026-12-01 to 2026-12-01", rows.get(0).get(0));
        assertEquals(List.of("SUMMARY", "VALUE"), rows.get(3).subList(0, 2));
        assertEquals(List.of("Completed Orders", "0"), rows.get(4).subList(0, 2));
        assertEquals(List.of("1/12/2026", "Tue 1 Dec", "0", "0.00", "0.00", "0.00", "0.00", "0.00", "0.00"), rows.get(14));
        assertEquals("TOP SELLING ITEMS", rows.get(16).get(0));
        assertEquals("TRANSACTIONS", rows.get(19).get(0));
    }

    @Test
    void reportFiltersSalesEscapesTextAndReconcilesOtherPayments() throws Exception {
        CompletedSale first = sale("A", 1, "Cash", "Apple, \"red\"", "0012", 2);
        CompletedSale second = sale("B", 3, "NETS", "Pear", "", 1);
        CompletedSale excluded = sale("C", 4, "Cash", "Excluded", "999", 1);
        LocalDate start = LocalDate.of(2026, 12, 1), end = LocalDate.of(2026, 12, 3);
        String csv = SalesReportCsv.format(new SalesSummary(GENERATED, start, end, null, List.of()),
                List.of(excluded, second, first));
        List<List<String>> rows = CsvCatalogLoader.parse(csv);
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("Completed Orders") && r.get(1).equals("2")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("Net Revenue") && r.get(1).equals("3.27")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("2/12/2026") && r.get(2).equals("0")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("3/12/2026")
                && r.get(7).equals("1.09") && r.get(8).equals("1.09")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("Apple, \"red\"")
                && r.get(1).equals("000A") && r.get(2).equals("2")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals(second.receiptNumber()) && r.get(4).equals("NETS")
                && r.get(3).equals("Completed")));
        assertFalse(csv.contains("Excluded"));
        assertEquals("sales-report-2026-12-01-to-2026-12-03.csv", SalesReportCsv.suggestedFileName(start, end));
    }

    @Test
    void openRangeOnlySpansMatchingSales() throws Exception {
        LocalDate end = LocalDate.of(2026, 12, 3);
        String csv = SalesReportCsv.format(new SalesSummary(GENERATED, null, end, null, List.of()),
                List.of(sale("A", 3, "Paynow QR", "A", "", 1)));
        List<List<String>> rows = CsvCatalogLoader.parse(csv);
        assertEquals(1, rows.stream().filter(r -> r.get(0).matches("[0-9]+/12/2026")).count());
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("3/12/2026") && r.get(6).equals("1.09")));
    }

    @Test
    void allPaymentBucketsAndHistoricalItemVersionsReconcile() throws Exception {
        SaleLine oldItem = new SaleLine("0001", "Old name", new BigDecimal("1.00"), 1, "0007");
        SaleLine renamedItem = new SaleLine("0001", "New\nname", new BigDecimal("2.00"), 1, "0008");
        CompletedSale card = new CompletedSale("card", LocalDateTime.of(2026, 12, 1, 9, 0),
                List.of(oldItem), new BigDecimal("1.00"), new BigDecimal("0.09"), new BigDecimal("1.09"), "Credit/Debit Card");
        CompletedSale custom = new CompletedSale("custom", LocalDateTime.of(2026, 12, 1, 10, 0),
                List.of(renamedItem), new BigDecimal("2.00"), new BigDecimal("0.18"), new BigDecimal("2.18"), "Voucher");
        LocalDate day = LocalDate.of(2026, 12, 1);
        List<List<String>> rows = CsvCatalogLoader.parse(SalesReportCsv.format(
                new SalesSummary(GENERATED, day, day, null, List.of()), List.of(custom, card)));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("1/12/2026")
                && r.get(5).equals("1.09") && r.get(7).equals("2.18") && r.get(8).equals("3.27")));
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals("Old name") && r.get(1).equals("0001")
                && r.get(2).equals("2") && r.get(3).equals("3.00")));
        assertEquals(1, rows.stream().filter(r -> r.get(1).equals("0001")).count());
        assertTrue(rows.stream().anyMatch(r -> r.get(0).equals(custom.receiptNumber()) && r.get(4).equals("Voucher")));
    }

    @Test
    void itemTaxAllocationReconcilesAndEqualTimeRowsSortByReceiptNumber() throws Exception {
        LocalDateTime at=LocalDateTime.of(2026,12,1,10,0);
        SaleLine first=new SaleLine("0001","First",new BigDecimal("0.05"),1);
        SaleLine second=new SaleLine("0002","Second",new BigDecimal("0.05"),1);
        CompletedSale later=new CompletedSale("a",at,List.of(first,second),
                new BigDecimal("0.10"),new BigDecimal("0.01"),new BigDecimal("0.11"),"Cash","R-01122026-00000001");
        CompletedSale earlier=new CompletedSale("z",at,List.of(first),
                new BigDecimal("0.05"),BigDecimal.ZERO,new BigDecimal("0.05"),"Cash","R-01122026-00000000");
        List<List<String>> rows=CsvCatalogLoader.parse(SalesReportCsv.format(
                new SalesSummary(GENERATED,null,null,null,List.of()),List.of(later,earlier)));
        assertTrue(rows.stream().anyMatch(r->r.get(1).equals("0001") && r.get(3).equals("0.10")
                && r.get(4).equals("0.01") && r.get(5).equals("0.11")));
        assertTrue(rows.stream().anyMatch(r->r.get(1).equals("0002") && r.get(3).equals("0.05")
                && r.get(4).equals("0.00") && r.get(5).equals("0.05")));
        List<String> numbers=rows.stream().map(r->r.get(0)).filter(v->v.matches("R-[0-9]{8}-[0-9]{8}")).toList();
        assertEquals(List.of(earlier.receiptNumber(),later.receiptNumber()),numbers);
    }
}
