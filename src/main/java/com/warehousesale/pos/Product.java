package com.warehousesale.pos;

import java.math.BigDecimal;

public record Product(String name, BigDecimal price, String barcode, String sku) {
    public Product(String name, BigDecimal price, String barcode) { this(name, price, barcode, ""); }
}
