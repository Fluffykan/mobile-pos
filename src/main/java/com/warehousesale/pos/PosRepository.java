package com.warehousesale.pos;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** SQLite persistence boundary for active, stashed and completed sales. */
public final class PosRepository {
    private static final List<String> DEFAULT_PAYMENT_METHODS = List.of("Cash", "Credit/Debit Card", "Paynow QR", "NETS");
    private static final DateTimeFormatter RECEIPT_DATE = DateTimeFormatter.ofPattern("ddMMyyyy");
    private final String url; private final Clock clock;
    public PosRepository(Path dbPath) { this(dbPath,Clock.systemDefaultZone()); }
    public PosRepository(Path dbPath, Clock clock) {
        Objects.requireNonNull(dbPath); this.clock=Objects.requireNonNull(clock); this.url="jdbc:sqlite:"+dbPath.toAbsolutePath(); initialize();
    }
    private Connection open() throws SQLException { Connection c=DriverManager.getConnection(url); try(Statement s=c.createStatement()){s.execute("PRAGMA foreign_keys=ON");} return c; }
    private void initialize(){
        try(Connection c=open();Statement s=c.createStatement()){
            s.execute("CREATE TABLE IF NOT EXISTS active_items(barcode TEXT PRIMARY KEY,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS stashes(id TEXT PRIMARY KEY,created_at TEXT NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS stash_items(stash_id TEXT NOT NULL REFERENCES stashes(id) ON DELETE CASCADE,barcode TEXT NOT NULL,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL,PRIMARY KEY(stash_id,barcode))");
            s.execute("CREATE TABLE IF NOT EXISTS sales(id TEXT PRIMARY KEY,completed_at TEXT NOT NULL,subtotal TEXT NOT NULL,gst TEXT NOT NULL,total TEXT NOT NULL)");
            try (ResultSet columns = c.getMetaData().getColumns(null, null, "sales", "paynow_uen")) {
                if (!columns.next()) s.execute("ALTER TABLE sales ADD COLUMN paynow_uen TEXT");
            }
            s.execute("CREATE TABLE IF NOT EXISTS sale_items(sale_id TEXT NOT NULL REFERENCES sales(id) ON DELETE CASCADE,barcode TEXT NOT NULL,name TEXT NOT NULL,price TEXT NOT NULL,qty INTEGER NOT NULL,PRIMARY KEY(sale_id,barcode))");
            for (String table : List.of("active_items", "stash_items", "sale_items")) {
                try (ResultSet columns = c.getMetaData().getColumns(null, null, table, "sku")) {
                    if (!columns.next()) s.execute("ALTER TABLE " + table + " ADD COLUMN sku TEXT NOT NULL DEFAULT ''");
                }
            }
            s.execute("CREATE TABLE IF NOT EXISTS payment_methods(name TEXT NOT NULL, name_key TEXT NOT NULL UNIQUE)");
            try (ResultSet columns = c.getMetaData().getColumns(null, null, "sales", "payment_method")) {
                if (!columns.next()) s.execute("ALTER TABLE sales ADD COLUMN payment_method TEXT NOT NULL DEFAULT 'Unknown'");
            }
            try (ResultSet columns = c.getMetaData().getColumns(null, null, "sales", "receipt_number")) {
                if (!columns.next()) s.execute("ALTER TABLE sales ADD COLUMN receipt_number TEXT NOT NULL DEFAULT ''");
            }
            s.execute("CREATE TABLE IF NOT EXISTS receipt_daily_counter(day TEXT PRIMARY KEY,value INTEGER NOT NULL)");
            List<String[]> legacy = new ArrayList<>();
            try (PreparedStatement sales=c.prepareStatement("SELECT id,completed_at,receipt_number FROM sales ORDER BY completed_at,rowid");
                 ResultSet rows=sales.executeQuery();
                 PreparedStatement seed=c.prepareStatement("INSERT INTO receipt_daily_counter(day,value) VALUES(?,?) ON CONFLICT(day) DO UPDATE SET value=MAX(value,excluded.value)")) {
                while(rows.next()) {
                    String id=rows.getString(1), date=rows.getString(2), number=rows.getString(3);
                    LocalDateTime completed=LocalDateTime.parse(date);
                    String day=completed.toLocalDate().toString();
                    if(number.matches("R-[0-9]{8}-[0-9]{8}")
                            && number.substring(2,10).equals(completed.format(RECEIPT_DATE))) {
                        seed.setString(1,day);seed.setLong(2,Long.parseLong(number.substring(11)));seed.executeUpdate();
                    }else legacy.add(new String[]{id,date});
                }
            }
            try (PreparedStatement update=c.prepareStatement("UPDATE sales SET receipt_number=? WHERE id=?")) {
                for(String[] old:legacy) {
                    update.setString(1,nextReceiptNumber(c,LocalDateTime.parse(old[1])));
                    update.setString(2,old[0]);update.executeUpdate();
                }
            }
            s.execute("CREATE UNIQUE INDEX IF NOT EXISTS sales_receipt_number ON sales(receipt_number)");
            s.execute("CREATE TABLE IF NOT EXISTS app_settings(key TEXT PRIMARY KEY,value TEXT NOT NULL)");
            try (ResultSet methods = s.executeQuery("SELECT COUNT(*) FROM payment_methods")) {
                if (methods.next() && methods.getInt(1) == 0) {
                    try (PreparedStatement insert = c.prepareStatement("INSERT INTO payment_methods(name,name_key) VALUES(?,?)")) {
                        for (String name : DEFAULT_PAYMENT_METHODS) {
                            insert.setString(1, name);insert.setString(2, paymentKey(name));insert.addBatch();
                        }
                        insert.executeBatch();
                    }
                }
            }
        }catch(SQLException e){throw failure(e);}
    }
    private static String paymentKey(String name) { return name.strip().toLowerCase(Locale.ROOT); }
    private static String receiptNumber(LocalDateTime at,long sequence) {
        if (sequence < 0 || sequence > 99_999_999L) throw new IllegalStateException("Daily receipt number limit reached");
        return "R-" + at.format(RECEIPT_DATE) + "-" + String.format(Locale.ROOT, "%08d", sequence);
    }
    private static String nextReceiptNumber(Connection c,LocalDateTime at) throws SQLException {
        try(PreparedStatement next=c.prepareStatement("INSERT INTO receipt_daily_counter(day,value) VALUES(?,0) ON CONFLICT(day) DO UPDATE SET value=value+1 RETURNING value")) {
            next.setString(1,at.toLocalDate().toString());
            try(ResultSet number=next.executeQuery()) {
                if(!number.next())throw new IllegalStateException("Receipt counter is unavailable");
                return receiptNumber(at,number.getLong(1));
            }
        }
    }
    public synchronized String getSetting(String key) {
        if (!List.of("company_name", "gst_registration_number", "paynow_uen").contains(key)) throw new IllegalArgumentException("Unknown setting");
        try (Connection c=open();PreparedStatement p=c.prepareStatement("SELECT value FROM app_settings WHERE key=?")) {
            p.setString(1,key);try(ResultSet r=p.executeQuery()){return r.next()?r.getString(1):"";}
        }catch(SQLException e){throw failure(e);}
    }
    public synchronized void saveSetting(String key, String rawValue) {
        if (!List.of("company_name", "gst_registration_number", "paynow_uen").contains(key)) throw new IllegalArgumentException("Unknown setting");
        String value=Objects.requireNonNull(rawValue).strip();
        if (key.equals("paynow_uen")) value = value.isEmpty() ? "" : PayNowQr.validateUen(value);
        if(value.length()>120||value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Use at most 120 characters without line breaks or control characters");
        try(Connection c=open();PreparedStatement p=c.prepareStatement("INSERT INTO app_settings(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
            p.setString(1,key);p.setString(2,value);p.executeUpdate();
        }catch(SQLException e){throw failure(e);}
    }
    public synchronized List<String> listPaymentMethods() {
        try (Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT name FROM payment_methods ORDER BY rowid")) {
            List<String> methods=new ArrayList<>();while(r.next())methods.add(r.getString(1));return methods;
        }catch(SQLException e){throw failure(e);}
    }
    public synchronized void addPaymentMethod(String rawName) {
        if(rawName==null||rawName.isBlank())throw new IllegalArgumentException("Enter a payment method name");
        String name=rawName.strip();
        if(name.length()>80||name.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Payment method name must be at most 80 characters and contain no control characters");
        try(Connection c=open();PreparedStatement p=c.prepareStatement("INSERT INTO payment_methods(name,name_key) VALUES(?,?)")) {
            p.setString(1,name);p.setString(2,paymentKey(name));p.executeUpdate();
        }catch(SQLException e){if(e.getMessage().contains("UNIQUE"))throw new IllegalArgumentException("A payment method with that name already exists");throw failure(e);}
    }
    public synchronized void deletePaymentMethod(String name) {
        Objects.requireNonNull(name);
        try(Connection c=open()) {
            c.setAutoCommit(false);
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM payment_methods")) {
                if(r.next()&&r.getInt(1)<=1)throw new IllegalStateException("At least one payment method must remain");
            }
            try(PreparedStatement p=c.prepareStatement("DELETE FROM payment_methods WHERE name_key=?")) {
                p.setString(1,paymentKey(name));if(p.executeUpdate()==0)throw new IllegalArgumentException("Payment method not found");
            }
            c.commit();
        }catch(SQLException e){throw failure(e);}
    }
    public synchronized List<SaleLine> loadActive(){try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT barcode,name,price,qty,sku FROM active_items ORDER BY rowid")){List<SaleLine> x=new ArrayList<>();while(r.next())x.add(line(r));return x;}catch(SQLException e){throw failure(e);}}
    public synchronized void saveActive(List<SaleLine> lines){try(Connection c=open()){c.setAutoCommit(false);try(Statement s=c.createStatement()){s.executeUpdate("DELETE FROM active_items");}try(PreparedStatement p=c.prepareStatement("INSERT INTO active_items(barcode,name,price,qty,sku) VALUES(?,?,?,?,?)")){for(SaleLine l:lines){p.setString(1,l.barcode());p.setString(2,l.name());p.setString(3,l.unitPrice().toPlainString());p.setInt(4,l.quantity());p.setString(5,l.sku());p.addBatch();}p.executeBatch();}c.commit();}catch(SQLException e){throw failure(e);}}
    public synchronized void cancelActive(){saveActive(List.of());}
    public synchronized String stashActive(){List<SaleLine> lines=loadActive();if(lines.isEmpty())throw new IllegalStateException("Cannot stash an empty sale");String id=UUID.randomUUID().toString();try(Connection c=open()){c.setAutoCommit(false);try(PreparedStatement s=c.prepareStatement("INSERT INTO stashes VALUES(?,?)")){s.setString(1,id);s.setString(2,LocalDateTime.now(clock).toString());s.executeUpdate();}try(PreparedStatement p=c.prepareStatement("INSERT INTO stash_items(stash_id,barcode,name,price,qty,sku) VALUES(?,?,?,?,?,?)")){for(SaleLine l:lines){p.setString(1,id);p.setString(2,l.barcode());p.setString(3,l.name());p.setString(4,l.unitPrice().toPlainString());p.setInt(5,l.quantity());p.setString(6,l.sku());p.addBatch();}p.executeBatch();}try(Statement s=c.createStatement()){s.executeUpdate("DELETE FROM active_items");}c.commit();return id;}catch(SQLException e){throw failure(e);}}
    public synchronized List<StashRecord> listStashes(){try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT id,created_at FROM stashes ORDER BY created_at")){List<StashRecord>x=new ArrayList<>();while(r.next()){String id=r.getString(1);List<SaleLine> lines=new ArrayList<>();try(PreparedStatement p=c.prepareStatement("SELECT barcode,name,price,qty,sku FROM stash_items WHERE stash_id=? ORDER BY rowid")){p.setString(1,id);try(ResultSet ir=p.executeQuery()){while(ir.next())lines.add(line(ir));}}x.add(new StashRecord(id,LocalDateTime.parse(r.getString(2)),lines.size(),SaleTotals.from(lines).total()));}return x;}catch(SQLException e){throw failure(e);}}
    public synchronized void resumeStash(String id){if(!loadActive().isEmpty())throw new IllegalStateException("Stash cannot be loaded while active sale has items");try(Connection c=open()){c.setAutoCommit(false);try(PreparedStatement q=c.prepareStatement("SELECT barcode,name,price,qty,sku FROM stash_items WHERE stash_id=? ORDER BY rowid")){q.setString(1,id);List<SaleLine> lines=new ArrayList<>();try(ResultSet r=q.executeQuery()){while(r.next())lines.add(line(r));}if(lines.isEmpty())throw new IllegalArgumentException("Stash not found or empty");try(PreparedStatement p=c.prepareStatement("INSERT INTO active_items(barcode,name,price,qty,sku) VALUES(?,?,?,?,?)")){for(SaleLine l:lines){p.setString(1,l.barcode());p.setString(2,l.name());p.setString(3,l.unitPrice().toPlainString());p.setInt(4,l.quantity());p.setString(5,l.sku());p.addBatch();}p.executeBatch();}}try(PreparedStatement d=c.prepareStatement("DELETE FROM stashes WHERE id=?")){d.setString(1,id);if(d.executeUpdate()==0)throw new IllegalArgumentException("Stash not found");}c.commit();}catch(SQLException e){throw failure(e);}}
    public synchronized List<SaleLine> getStashLines(String id){try(Connection c=open();PreparedStatement p=c.prepareStatement("SELECT barcode,name,price,qty,sku FROM stash_items WHERE stash_id=? ORDER BY rowid")){p.setString(1,id);try(ResultSet r=p.executeQuery()){List<SaleLine> lines=new ArrayList<>();while(r.next())lines.add(line(r));return lines;}}catch(SQLException e){throw failure(e);}}
    public synchronized void deleteStash(String id){deleteStashes(List.of(id));}
    public synchronized void deleteStashes(Collection<String> ids){Objects.requireNonNull(ids);if(ids.isEmpty())return;try(Connection c=open()){c.setAutoCommit(false);try(PreparedStatement p=c.prepareStatement("DELETE FROM stashes WHERE id=?")){for(String id:ids){p.setString(1,id);p.addBatch();}p.executeBatch();}c.commit();}catch(SQLException e){throw failure(e);}}
    public synchronized CompletedSale complete(List<SaleLine> lines){return complete(lines,"Cash");}
    public synchronized CompletedSale complete(List<SaleLine> lines,String paymentMethod){
        if(lines.isEmpty())throw new IllegalArgumentException("Cannot complete an empty sale");
        if(paymentMethod==null||paymentMethod.isBlank())throw new IllegalArgumentException("Select a payment method");
        SaleTotals t=SaleTotals.from(lines);String id=UUID.randomUUID().toString();LocalDateTime now=LocalDateTime.now(clock);
        try(Connection c=open()){
            c.setAutoCommit(false);
            String savedMethod, receiptNumber;
            String savedUen;
            try(PreparedStatement p=c.prepareStatement("SELECT value FROM app_settings WHERE key='paynow_uen'")){
                try(ResultSet r=p.executeQuery()){savedUen=r.next()&&!r.getString(1).isBlank()?r.getString(1):null;}
            }
            try(PreparedStatement p=c.prepareStatement("SELECT name FROM payment_methods WHERE name_key=?")){
                p.setString(1,paymentKey(paymentMethod));try(ResultSet r=p.executeQuery()){
                    if(!r.next())throw new IllegalArgumentException("Payment method is no longer available");
                    savedMethod=r.getString(1);
                }
            }
            receiptNumber=nextReceiptNumber(c,now);
            try(PreparedStatement p=c.prepareStatement("INSERT INTO sales(id,completed_at,subtotal,gst,total,payment_method,receipt_number,paynow_uen) VALUES(?,?,?,?,?,?,?,?)")){
                p.setString(1,id);p.setString(2,now.toString());p.setString(3,t.subtotal().toPlainString());p.setString(4,t.gst().toPlainString());p.setString(5,t.total().toPlainString());p.setString(6,savedMethod);p.setString(7,receiptNumber);p.setString(8,savedUen);p.executeUpdate();
            }
            try(PreparedStatement p=c.prepareStatement("INSERT INTO sale_items(sale_id,barcode,name,price,qty,sku) VALUES(?,?,?,?,?,?)")){
                for(SaleLine l:lines){p.setString(1,id);p.setString(2,l.barcode());p.setString(3,l.name());p.setString(4,l.unitPrice().toPlainString());p.setInt(5,l.quantity());p.setString(6,l.sku());p.addBatch();}p.executeBatch();
            }
            try(Statement s=c.createStatement()){s.executeUpdate("DELETE FROM active_items");}
            c.commit();return new CompletedSale(id,now,List.copyOf(lines),t.subtotal(),t.gst(),t.total(),savedMethod,receiptNumber,savedUen);
        }catch(SQLException e){throw failure(e);}
    }
    public synchronized List<CompletedSale> listSales(){try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT id FROM sales ORDER BY completed_at DESC")){List<String> ids=new ArrayList<>();while(r.next())ids.add(r.getString(1));List<CompletedSale> out=new ArrayList<>();for(String id:ids)getSale(id).ifPresent(out::add);return out;}catch(SQLException e){throw failure(e);}}
    public synchronized Optional<CompletedSale> getSale(String id){try(Connection c=open();PreparedStatement p=c.prepareStatement("SELECT completed_at,subtotal,gst,total,payment_method,receipt_number,paynow_uen FROM sales WHERE id=?")){p.setString(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())return Optional.empty();LocalDateTime at=LocalDateTime.parse(r.getString(1));List<SaleLine> lines=new ArrayList<>();try(PreparedStatement q=c.prepareStatement("SELECT barcode,name,price,qty,sku FROM sale_items WHERE sale_id=? ORDER BY rowid")){q.setString(1,id);try(ResultSet ir=q.executeQuery()){while(ir.next())lines.add(line(ir));}}return Optional.of(new CompletedSale(id,at,List.copyOf(lines),new BigDecimal(r.getString(2)),new BigDecimal(r.getString(3)),new BigDecimal(r.getString(4)),r.getString(5),r.getString(6),r.getString(7)));}}catch(SQLException e){throw failure(e);}}
    public synchronized void deleteSale(String id){deleteSales(List.of(id));}
    public synchronized void deleteSales(Collection<String> ids){Objects.requireNonNull(ids);if(ids.isEmpty())return;try(Connection c=open()){c.setAutoCommit(false);try(PreparedStatement p=c.prepareStatement("DELETE FROM sales WHERE id=?")){for(String id:ids){p.setString(1,id);p.addBatch();}p.executeBatch();}c.commit();}catch(SQLException e){throw failure(e);}}
    private static SaleLine line(ResultSet r)throws SQLException{return new SaleLine(r.getString(1),r.getString(2),new BigDecimal(r.getString(3)),r.getInt(4),r.getString(5));}
    static RuntimeException failure(SQLException e){return new IllegalStateException("Local database error: "+e.getMessage(),e);}
}
