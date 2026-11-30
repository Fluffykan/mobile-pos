package com.warehousesale.pos;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record CatalogLoadResult(Path source, Map<String, Product> products, List<String> diagnostics) {
    public boolean usable() { return products != null && !products.isEmpty(); }
}
