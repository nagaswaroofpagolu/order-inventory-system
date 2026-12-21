import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class InventoryTest {
    static void check(boolean condition,String reason){if(!condition)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        Path folder=Files.createTempDirectory("inventory-test");
        Path p=folder.resolve("data.tsv");
        Inventory.Store store=args.length>0&&args[0].equals("file")?new Inventory.FileStore(p):new Inventory.SqliteStore(folder.resolve("test.db"));
        Inventory inv=new Inventory(store);
        var order=inv.createOrder(Map.of(1,2,2,1));
        check(order.totalPaise()==519700,"Order total");check(inv.snapshot().products().get(1).stock()==16,"Stock reduced");
        try{inv.createOrder(Map.of(1,1,2,999));throw new AssertionError("Oversell accepted");}catch(IllegalArgumentException expected){}
        check(inv.snapshot().products().get(1).stock()==16,"Atomic rollback on invalid cart");
        inv.transition(order.id(),"CANCELLED");check(inv.snapshot().products().get(1).stock()==18,"Cancellation stock restored");
        try{inv.transition(order.id(),"CANCELLED");throw new AssertionError("Double cancellation");}catch(IllegalArgumentException expected){}
        inv.restock(4,3);check(inv.snapshot().products().get(4).stock()==8,"Restock");
        inv.addProduct("Test product",5000,1);
        AtomicInteger success=new AtomicInteger();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        for(int i=0;i<2;i++)pool.submit(()->{try{inv.createOrder(Map.of(5,1));success.incrementAndGet();}catch(IllegalArgumentException expected){}catch(Exception e){throw new RuntimeException(e);}});
        pool.shutdown();check(pool.awaitTermination(10,TimeUnit.SECONDS),"Timeout");
        check(success.get()==1,"Concurrent last-item purchase must succeed exactly once");check(inv.snapshot().products().get(5).stock()==0,"No oversell");
        Inventory restored=new Inventory(store);check(restored.snapshot().orders().size()==2,"Orders persist");check(restored.snapshot().products().get(5).stock()==0,"Stock persists");
        inv.editProduct(1,"Updated keyboard",200000);check(inv.snapshot().products().get(1).pricePaise()==200000,"Product edit");check(inv.snapshot().orders().get(1).items().stream().filter(l->l.productId()==1).findFirst().orElseThrow().pricePaise()==149900,"Historic price unchanged");
        inv.transition(2,"FULFILLED");check(inv.snapshot().orders().get(2).status().equals("FULFILLED"),"Fulfillment");
        System.out.println("PASS: pricing, stock, rollback, cancellation, restock, concurrency, persistence and fulfillment.");
    }
}
