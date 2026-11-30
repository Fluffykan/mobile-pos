package com.warehousesale.pos;
import java.math.BigDecimal; import java.time.format.DateTimeFormatter;
public final class ReceiptFormatter {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private ReceiptFormatter(){}
    public static String receipt(CompletedSale s){StringBuilder b=new StringBuilder("WAREHOUSE SALE\nReceipt ").append(s.id()).append("\n").append(DATE.format(s.completedAt())).append("\n\n");for(SaleLine l:s.lines())b.append(l.name()).append("\n").append(l.barcode()).append("  ").append(m(l.unitPrice())).append(" x ").append(l.quantity()).append(" = ").append(m(l.lineTotal())).append("\n");return b.append("\nSubtotal  ").append(m(s.subtotal())).append("\nGST (9%)  ").append(m(s.gst())).append("\nTOTAL  ").append(m(s.total())).append("\n").toString();}
    public static String summary(SalesSummary s){StringBuilder b=new StringBuilder("CUMULATIVE SALES SUMMARY\nGenerated ").append(DATE.format(s.generatedAt())).append("\nTransactions: ").append(s.totals().transactionCount()).append("\nSubtotal: ").append(m(s.totals().subtotal())).append("\nGST: ").append(m(s.totals().gst())).append("\nTotal: ").append(m(s.totals().total())).append("\n\nItems sold\n");for(ItemRanking i:s.items())b.append(i.barcode()).append("  ").append(i.name()).append("  qty ").append(i.quantity()).append("\n");return b.toString();}
    private static String m(BigDecimal n){return n.setScale(2).toPlainString();}
}
