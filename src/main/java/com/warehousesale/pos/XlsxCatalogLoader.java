package com.warehousesale.pos;

import org.w3c.dom.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads the product fields from the Summary Data worksheet in an XLSX workbook. */
public final class XlsxCatalogLoader {
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";

    public CatalogLoadResult load(Path path) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Document workbook = xml(read(zip, "xl/workbook.xml"));
            Document relationships = xml(read(zip, "xl/_rels/workbook.xml.rels"));
            String sheetPath = findSheetPath(workbook, relationships);
            List<String> shared = sharedStrings(zip);
            Document sheet = xml(read(zip, sheetPath));
            List<Element> rows = elements(sheet.getElementsByTagNameNS(MAIN, "row"));
            if (rows.isEmpty()) throw new IOException("Summary Data worksheet is empty");
            Map<String,Integer> columns = Map.of();
            int headerRow = -1;
            for (int i=0; i<rows.size(); i++) {
                Map<String,Integer> candidate = new HashMap<>();
                Map<Integer,String> values = rowValues(rows.get(i), shared);
                for (Map.Entry<Integer,String> cell : values.entrySet()) {
                    String key = cell.getValue().strip().toLowerCase(Locale.ROOT);
                    if (key.equals("product barcode")) candidate.put("barcode", cell.getKey());
                    if (key.equals("product short name")) candidate.put("name", cell.getKey());
                    if (key.equals("price")) candidate.put("price", cell.getKey());
                }
                if (candidate.keySet().containsAll(List.of("barcode","name","price"))) { columns=candidate; headerRow=i; break; }
            }
            if (headerRow < 0) throw new IOException("Required headers Product Barcode, Product Short Name and Price were not found in Summary Data");
            Map<String,Product> products = new LinkedHashMap<>(); List<String> diagnostics = new ArrayList<>();
            for (int r=headerRow+1; r<rows.size(); r++) {
                Map<Integer,String> values = rowValues(rows.get(r), shared);
                String barcode=value(values,columns.get("barcode"));
                String name=value(values,columns.get("name"));
                String rawPrice=value(values,columns.get("price"));
                if (values.values().stream().allMatch(String::isBlank)) continue;
                String reason=null; BigDecimal price=null;
                if (barcode.isBlank()) reason="missing barcode";
                else if(name.isBlank()) reason="missing name";
                else try { price=new BigDecimal(rawPrice.strip()).setScale(2, RoundingMode.HALF_UP); if(price.signum()<0 || price.scale()>2) reason="price must be nonnegative with at most 2 decimal places"; }
                    catch(Exception ex){reason="missing or invalid price";}
                if(reason==null && products.containsKey(barcode)) reason="duplicate barcode";
                int rowNumber = Integer.parseInt(rows.get(r).getAttribute("r"));
                if(reason!=null) diagnostics.add("Row "+rowNumber+": "+reason);
                else products.put(barcode,new Product(name,price.setScale(2),barcode));
            }
            return new CatalogLoadResult(path,Collections.unmodifiableMap(products),List.copyOf(diagnostics));
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException("Could not read XLSX workbook: "+e.getMessage(),e); }
    }

    private static String findSheetPath(Document workbook, Document rels) throws IOException {
        String id=null; NodeList sheets=workbook.getElementsByTagNameNS(MAIN,"sheet");
        for(int i=0;i<sheets.getLength();i++){Element s=(Element)sheets.item(i);if("Summary Data".equals(s.getAttribute("name"))){id=s.getAttributeNS(REL,"id");break;}}
        if(id==null)throw new IOException("Required worksheet Summary Data was not found");
        NodeList links=rels.getElementsByTagNameNS(PKG_REL,"Relationship");
        for(int i=0;i<links.getLength();i++){Element e=(Element)links.item(i);if(id.equals(e.getAttribute("Id"))){String target=e.getAttribute("Target");return target.startsWith("/")?target.substring(1):"xl/"+target;}}
        throw new IOException("Summary Data worksheet could not be located");
    }
    private static List<String> sharedStrings(ZipFile zip) throws Exception {
        ZipEntry entry=zip.getEntry("xl/sharedStrings.xml"); if(entry==null)return List.of();
        Document doc=xml(zip.getInputStream(entry)); NodeList strings=doc.getElementsByTagNameNS(MAIN,"si"); List<String> out=new ArrayList<>();
        for(int i=0;i<strings.getLength();i++){NodeList ts=((Element)strings.item(i)).getElementsByTagNameNS(MAIN,"t");StringBuilder b=new StringBuilder();for(int j=0;j<ts.getLength();j++)b.append(ts.item(j).getTextContent());out.add(b.toString());}return out;
    }
    private static Map<Integer,String> rowValues(Element row,List<String> shared) throws IOException {
        Map<Integer,String> out=new HashMap<>(); NodeList cells=row.getElementsByTagNameNS(MAIN,"c");
        for(int i=0;i<cells.getLength();i++){Element c=(Element)cells.item(i);int col=column(c.getAttribute("r"));String type=c.getAttribute("t");String value="";
            if(type.equals("inlineStr")){NodeList ts=c.getElementsByTagNameNS(MAIN,"t");StringBuilder b=new StringBuilder();for(int j=0;j<ts.getLength();j++)b.append(ts.item(j).getTextContent());value=b.toString();}
            else {NodeList vs=c.getElementsByTagNameNS(MAIN,"v");if(vs.getLength()>0){value=vs.item(0).getTextContent();if(type.equals("s")){int ix=Integer.parseInt(value);if(ix<0||ix>=shared.size())throw new IOException("Invalid shared string index");value=shared.get(ix);}else if(type.equals("b"))value=value.equals("1")?"TRUE":"FALSE";}}
            out.put(col,value);
        }return out;
    }
    private static int column(String cell) throws IOException {int n=0;for(char c:cell.toCharArray()){if(!Character.isLetter(c))break;n=n*26+(Character.toUpperCase(c)-'A'+1);}if(n==0)throw new IOException("Invalid worksheet cell reference: "+cell);return n-1;}
    private static String value(Map<Integer,String> row,Integer col){return row.getOrDefault(col,"");}
    private static List<Element> elements(NodeList nodes){List<Element> out=new ArrayList<>();for(int i=0;i<nodes.getLength();i++)out.add((Element)nodes.item(i));return out;}
    private static InputStream read(ZipFile zip,String name)throws IOException{ZipEntry e=zip.getEntry(name);if(e==null)throw new IOException("Workbook is missing "+name);return zip.getInputStream(e);}
    private static Document xml(InputStream in)throws Exception{try(in){DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");return f.newDocumentBuilder().parse(in);}}
}
