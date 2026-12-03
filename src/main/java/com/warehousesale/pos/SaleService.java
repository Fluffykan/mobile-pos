package com.warehousesale.pos;
import java.util.*;

/** Checkout behavior, independent from the JavaFX presentation. */
public final class SaleService {
    public enum LastSixScanResult { ADDED, INVALID, NOT_FOUND, AMBIGUOUS }
    private final PosRepository repository; private final Map<String,Product> catalog; private List<SaleLine> lines;
    public SaleService(PosRepository repository, Map<String,Product> catalog){this.repository=Objects.requireNonNull(repository);this.catalog=Map.copyOf(catalog);this.lines=new ArrayList<>(repository.loadActive());}
    public synchronized boolean scan(String barcode){if(barcode==null||barcode.isBlank())return false;Product p=catalog.get(barcode);if(p==null)return false;add(p);return true;}
    public synchronized LastSixScanResult scanLastSix(String suffix){
        if(suffix==null||!suffix.matches("[0-9]{6}"))return LastSixScanResult.INVALID;
        List<Product> matches=catalog.values().stream().filter(p->p.barcode().endsWith(suffix)).toList();
        if(matches.isEmpty())return LastSixScanResult.NOT_FOUND;
        if(matches.size()>1)return LastSixScanResult.AMBIGUOUS;
        add(matches.get(0));
        return LastSixScanResult.ADDED;
    }
    private void add(Product p){List<SaleLine> next=new ArrayList<>(lines);for(int i=0;i<next.size();i++){SaleLine l=next.get(i);if(l.barcode().equals(p.barcode())){next.set(i,new SaleLine(l.barcode(),l.name(),l.unitPrice(),l.quantity()+1,l.sku()));persist(next);return;}}next.add(new SaleLine(p.barcode(),p.name(),p.price(),1,p.sku()));persist(next);}
    public synchronized void setQuantity(String barcode,String raw){int q;try{if(raw==null||!raw.matches("[0-9]+"))throw new NumberFormatException();q=Integer.parseInt(raw);if(q<1)throw new NumberFormatException();}catch(NumberFormatException e){throw new IllegalArgumentException("Quantity must be a positive whole number");}for(int i=0;i<lines.size();i++)if(lines.get(i).barcode().equals(barcode)){List<SaleLine> next=new ArrayList<>(lines);SaleLine l=next.get(i);next.set(i,new SaleLine(l.barcode(),l.name(),l.unitPrice(),q,l.sku()));persist(next);return;}throw new IllegalArgumentException("Item is not in the active sale");}
    public synchronized void remove(String barcode){List<SaleLine> next=new ArrayList<>(lines);if(next.removeIf(l->l.barcode().equals(barcode)))persist(next);}
    public synchronized List<SaleLine> lines(){return List.copyOf(lines);} public synchronized SaleTotals totals(){return SaleTotals.from(lines);}
    public synchronized void cancel(){repository.cancelActive();lines.clear();}
    public synchronized String stash(){String id=repository.stashActive();lines.clear();return id;}
    public synchronized CompletedSale complete(String paymentMethod){CompletedSale sale=repository.complete(lines,paymentMethod);lines.clear();return sale;}
    private void persist(List<SaleLine> next){repository.saveActive(next);lines=next;}
}
