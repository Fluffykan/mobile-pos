package com.warehousesale.pos;
import java.math.*; import java.util.*;
public record SaleTotals(BigDecimal subtotal, BigDecimal gst, BigDecimal total) {
 public static SaleTotals from(List<SaleLine> lines){ BigDecimal sub=lines.stream().map(SaleLine::lineTotal).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2); BigDecimal tax=sub.multiply(new BigDecimal("0.09")).setScale(2,RoundingMode.HALF_UP); return new SaleTotals(sub,tax,sub.add(tax).setScale(2)); }
}
