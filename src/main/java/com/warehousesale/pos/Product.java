package com.warehousesale.pos;

import java.math.BigDecimal;

public record Product(String name, BigDecimal price, String barcode) { }
