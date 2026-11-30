package com.warehousesale.pos;
import java.math.BigDecimal;
public record ItemRanking(String barcode, String name, int quantity, BigDecimal revenue) { }
