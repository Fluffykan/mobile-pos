package com.warehousesale.pos;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class CsvCatalogLoader {
    public CatalogLoadResult load(Path path) throws IOException {
        String contents;
        try {
            contents = Files.readString(path, StandardCharsets.UTF_8);
        } catch (CharacterCodingException invalidUtf8) {
            // Spreadsheet CSV exports on Windows commonly use this encoding.
            contents = Files.readString(path, Charset.forName("windows-1252"));
        }
        List<List<String>> rows = parse(contents);
        if (rows.isEmpty()) throw new IOException("CSV is empty");
        List<String> header = new ArrayList<>(rows.get(0).stream().map(String::trim).toList());
        if (!header.isEmpty() && header.get(0).startsWith("\uFEFF")) {
            header.set(0, header.get(0).substring(1));
        }
        Map<String,Integer> ix = new HashMap<>();
        for(int i=0;i<header.size();i++) ix.putIfAbsent(header.get(i).toLowerCase(Locale.ROOT),i);
        if(!ix.keySet().containsAll(List.of("name","price","barcode"))) throw new IOException("Required headers Name, Price and Barcode were not found");
        Map<String,Product> products = new LinkedHashMap<>(); List<String> errors = new ArrayList<>();
        for(int r=1;r<rows.size();r++) {
            List<String> row=rows.get(r); if(row.size()==1 && row.get(0).isBlank()) continue;
            String name=get(row,ix.get("name")).trim(), barcode=get(row,ix.get("barcode")).trim(), rawPrice=get(row,ix.get("price")).trim();
            String reason=null; BigDecimal price=null;
            if(name.isBlank()) reason="missing name";
            else if(barcode.isBlank()) reason="missing barcode";
            else try { price=new BigDecimal(rawPrice); if(price.signum()<0 || price.scale()>2) reason="price must be nonnegative with at most 2 decimal places"; }
                 catch(Exception e) { reason="missing or invalid price"; }
            if(reason==null && products.containsKey(barcode)) reason="duplicate barcode";
            if(reason!=null) errors.add("Record "+(r+1)+": "+reason);
            else products.put(barcode,new Product(name,price.setScale(2),barcode,ix.containsKey("sku")?get(row,ix.get("sku")).trim():""));
        }
        return new CatalogLoadResult(path,Collections.unmodifiableMap(products),List.copyOf(errors));
    }
    private static String get(List<String> r,int i){ return i<r.size()?r.get(i):""; }
    static List<List<String>> parse(String s) throws IOException {
        List<List<String>> out=new ArrayList<>(); List<String> row=new ArrayList<>(); StringBuilder field=new StringBuilder(); boolean quoted=false;
        for(int i=0;i<s.length();i++) { char c=s.charAt(i);
            if(quoted) { if(c=='"') { if(i+1<s.length()&&s.charAt(i+1)=='"'){field.append('"');i++;} else quoted=false; } else field.append(c); }
            else if(c=='"'&&field.length()==0) quoted=true;
            else if(c==','){row.add(field.toString());field.setLength(0);}
            else if(c=='\n'||c=='\r'){ if(c=='\r'&&i+1<s.length()&&s.charAt(i+1)=='\n')i++;row.add(field.toString());field.setLength(0);out.add(row);row=new ArrayList<>(); }
            else field.append(c);
        }
        if(quoted) throw new IOException("Unclosed quoted field");
        if(field.length()>0||!row.isEmpty()){row.add(field.toString());out.add(row);} return out;
    }
}
