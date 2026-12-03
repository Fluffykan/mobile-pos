package com.warehousesale.pos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Parses CSV text for report composition and spreadsheet export. */
public final class CsvTextParser {
    private CsvTextParser() { }

    public static List<List<String>> parse(String text) throws IOException {
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { field.append('"'); i++; }
                    else quoted = false;
                } else field.append(c);
            } else if (c == '"' && field.length() == 0) quoted = true;
            else if (c == ',') { row.add(field.toString()); field.setLength(0); }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString()); field.setLength(0); out.add(row); row = new ArrayList<>();
            } else field.append(c);
        }
        if (quoted) throw new IOException("Unclosed quoted field");
        if (field.length() > 0 || !row.isEmpty()) { row.add(field.toString()); out.add(row); }
        return out;
    }
}
