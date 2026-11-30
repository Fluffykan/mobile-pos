package com.warehousesale.pos;

import java.math.*; import java.time.*; import java.util.*; import java.util.stream.*;

public final class SalesStatistics {
    private final PosRepository repository; private final Clock clock;
    public SalesStatistics(PosRepository repository){this(repository,Clock.systemDefaultZone());}
    public SalesStatistics(PosRepository repository,Clock clock){this.repository=Objects.requireNonNull(repository);this.clock=Objects.requireNonNull(clock);}
    public StatsSnapshot overall(){return aggregate(repository.listSales());}
    public RangeStatistics forRange(LocalDate start,LocalDate end){if(end.isBefore(start))throw new IllegalArgumentException("End date must not be before start date");List<CompletedSale> sales=repository.listSales().stream().filter(s->!s.completedAt().toLocalDate().isBefore(start)&&!s.completedAt().toLocalDate().isAfter(end)).toList();StatsSnapshot t=aggregate(sales);int days=(int)(end.toEpochDay()-start.toEpochDay()+1);return new RangeStatistics(t,t.total().divide(BigDecimal.valueOf(days),2,RoundingMode.HALF_UP),days);}
    public List<ItemRanking> quantityRanking(){return rankings().stream().sorted(Comparator.comparingInt(ItemRanking::quantity).reversed().thenComparing(ItemRanking::barcode)).toList();}
    public List<ItemRanking> revenueRanking(){return rankings().stream().sorted(Comparator.comparing(ItemRanking::revenue).reversed().thenComparing(ItemRanking::barcode)).toList();}
    public SalesSummary summary(){return summary(null,null);}
    public SalesSummary summary(LocalDate start,LocalDate end){
        if(start!=null&&end!=null&&end.isBefore(start))throw new IllegalArgumentException("End date must not be before start date");
        LocalDateTime generated=LocalDateTime.now(clock);
        List<CompletedSale> sales=repository.listSales().stream().filter(s->{
            LocalDate date=s.completedAt().toLocalDate();
            return !s.completedAt().isAfter(generated)
                    &&(start==null||!date.isBefore(start))&&(end==null||!date.isAfter(end));
        }).toList();
        return new SalesSummary(generated,start,end,aggregate(sales),rankings(sales));
    }
    private List<ItemRanking> rankings(){return rankings(repository.listSales());}
    private List<ItemRanking> rankings(List<CompletedSale> sales){Map<String,List<SaleLine>> grouped=sales.stream().flatMap(s->s.lines().stream()).collect(Collectors.groupingBy(SaleLine::barcode));return grouped.entrySet().stream().map(e->{List<SaleLine> ls=e.getValue();int q=ls.stream().mapToInt(SaleLine::quantity).sum();BigDecimal rev=ls.stream().map(SaleLine::lineTotal).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2);return new ItemRanking(e.getKey(),ls.get(0).name(),q,rev);}).toList();}
    private static StatsSnapshot aggregate(List<CompletedSale> sales){return new StatsSnapshot(sales.size(),sum(sales,CompletedSale::subtotal),sum(sales,CompletedSale::gst),sum(sales,CompletedSale::total));}
    private static BigDecimal sum(List<CompletedSale> sales,java.util.function.Function<CompletedSale,BigDecimal> f){return sales.stream().map(f).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(2);}
}
