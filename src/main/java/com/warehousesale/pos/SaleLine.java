package com.warehousesale.pos;

import java.math.BigDecimal;

public record SaleLine(String barcode, String name, BigDecimal unitPrice, int quantity, String sku) {
    public SaleLine(String barcode, String name, BigDecimal unitPrice, int quantity) { this(barcode, name, unitPrice, quantity, ""); }
    public SaleLine { if(quantity<1) throw new IllegalArgumentException("Quantity must be positive"); unitPrice=unitPrice.setScale(2); sku=sku==null?"":sku; }
    public BigDecimal lineTotal(){ return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2); }
}
