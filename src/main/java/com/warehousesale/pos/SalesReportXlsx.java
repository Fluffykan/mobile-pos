package com.warehousesale.pos;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes the existing side-by-side sales report as a typed, macro-free XLSX workbook. */
public final class SalesReportXlsx {
    private static final int COLUMN_COUNT = 21;

    private SalesReportXlsx() { }

    public static String suggestedFileName(java.time.LocalDate from, java.time.LocalDate to) {
        return SalesReportCsv.suggestedFileName(from, to).replaceFirst("(?i)\\.csv$", ".xlsx");
    }

    public static void write(Path destination, SalesSummary summary, List<CompletedSale> allSales) throws IOException {
        write(destination, SalesReportCsv.format(summary, allSales));
    }

    public static void write(Path destination, String csv) throws IOException {
        List<List<String>> rows = CsvCatalogLoader.parse(csv);
        try (OutputStream stream = Files.newOutputStream(destination);
             ZipOutputStream zip = new ZipOutputStream(stream, StandardCharsets.UTF_8)) {
            entry(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Default Extension="xml" ContentType="application/xml"/>
                      <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                      <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    </Types>
                    """);
            entry(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>
                    """);
            entry(zip, "xl/workbook.xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Sales Report" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                    """);
            entry(zip, "xl/_rels/workbook.xml.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                    """);
            entry(zip, "xl/worksheets/sheet1.xml", worksheet(rows));
        }
    }

    private static String worksheet(List<List<String>> rows) throws IOException {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><cols><col min=\"2\" max=\"2\" width=\"")
                .append(barcodeColumnWidth(rows)).append("\" customWidth=\"1\"/></cols><sheetData>");
        boolean summaryValues = false, dailyRows = false, topRows = false, transactionRows = false;
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (row.isEmpty()) continue;
            String first = cell(row, 0);
            if ("SUMMARY".equals(first)) summaryValues = true;
            else if ("DAY-BY-DAY BREAKDOWN".equals(first)) { summaryValues = false; dailyRows = false; }
            else if ("TOP SELLING ITEMS".equals(first)) { dailyRows = false; topRows = false; }
            if ("TRANSACTIONS".equals(cell(row, 10))) { topRows = false; transactionRows = false; }
            if ("Date".equals(first) && "Day".equals(cell(row, 1))) dailyRows = true;
            if ("Item".equals(first) && "Barcode".equals(cell(row, 1))) topRows = true;
            if ("Receipt Number".equals(cell(row, 10))) transactionRows = true;
            if (allBlank(row)) {
                summaryValues = false;
                dailyRows = false;
                topRows = false;
                continue;
            }

            xml.append("<row r=\"").append(r + 1).append("\">");
            for (int c = 0; c < Math.min(COLUMN_COUNT, row.size()); c++) {
                String value = row.get(c);
                if (value.isEmpty()) continue;
                String address = column(c + 1) + (r + 1);
                if (numeric(summaryValues, dailyRows, topRows, transactionRows, row, c)) {
                    try {
                        BigDecimal number = new BigDecimal(value);
                        xml.append("<c r=\"").append(address).append("\"><v>")
                                .append(number.stripTrailingZeros().toPlainString()).append("</v></c>");
                    } catch (NumberFormatException ex) {
                        throw new IOException("Sales report contains an invalid numeric value", ex);
                    }
                } else {
                    xml.append("<c r=\"").append(address).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                            .append(escape(value)).append("</t></is></c>");
                }
            }
            xml.append("</row>");
        }
        return xml.append("</sheetData></worksheet>").toString();
    }

    private static boolean numeric(boolean summary, boolean daily, boolean top, boolean transactions,
                                   List<String> row, int column) {
        if ("Date".equals(cell(row, 0)) && "Day".equals(cell(row, 1))) return false;
        if ("Item".equals(cell(row, 0)) && "Barcode".equals(cell(row, 1))) return false;
        if ("Receipt Number".equals(cell(row, 10))) return false;
        if (summary && column == 1 && List.of("Completed Orders", "Units Sold", "Gross Subtotal",
                "Tax Collected", "Net Revenue", "Average Ticket", "Refunded/Voided Orders").contains(cell(row, 0))) return true;
        if (daily && column >= 2 && column <= 9) return true;
        if (top && column >= 2 && column <= 5) return true;
        return transactions && column >= 16 && column <= 20;
    }

    private static String cell(List<String> row, int column) {
        return column < row.size() ? row.get(column) : "";
    }

    private static boolean allBlank(List<String> row) {
        return row.stream().allMatch(String::isEmpty);
    }

    private static int barcodeColumnWidth(List<List<String>> rows) {
        int longest = rows.stream().mapToInt(row -> cell(row, 1).length()).max().orElse(8);
        return Math.min(255, Math.max(12, longest + 2));
    }

    private static String column(int number) {
        StringBuilder result = new StringBuilder();
        while (number > 0) {
            number--;
            result.append((char) ('A' + number % 26));
            number /= 26;
        }
        return result.reverse().toString();
    }

    private static String escape(String text) throws IOException {
        StringBuilder result = new StringBuilder(text.length());
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (!(codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD
                    || codePoint >= 0x20 && codePoint <= 0xD7FF
                    || codePoint >= 0xE000 && codePoint <= 0xFFFD
                    || codePoint >= 0x10000 && codePoint <= 0x10FFFF)) {
                throw new IOException("Report text contains a character that cannot be stored in an XLSX cell");
            }
            if (codePoint == '&') result.append("&amp;");
            else if (codePoint == '<') result.append("&lt;");
            else if (codePoint == '>') result.append("&gt;");
            else if (codePoint == '\r') result.append("&#13;");
            else result.appendCodePoint(codePoint);
        }
        return result.toString();
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
