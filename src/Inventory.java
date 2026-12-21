import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import java.util.*;
import java.util.stream.Collectors;

public final class Inventory {
    public record Product(int id,String name,long pricePaise,int stock,String category,String supplier,int reorderPoint) {
        public Product(int id,String name,long pricePaise,int stock){this(id,name,pricePaise,stock,"General","Unassigned",5);}
        Product withStock(int qty){return new Product(id,name,pricePaise,qty,category,supplier,reorderPoint);}
        Product withPriceName(String n,long price){return new Product(id,n,price,stock,category,supplier,reorderPoint);}
    }
    public record Line(int productId,String name,int qty,long pricePaise) {}
    public record Order(int id,List<Line> items,long totalPaise,String status,String created) {
        public Order { items=List.copyOf(items); }
        Order withStatus(String s){return new Order(id,items,totalPaise,s,created);}
    }
    public record Snapshot(Map<Integer,Product> products,Map<Integer,Order> orders,int nextId) {}
    public interface Store { Snapshot load() throws Exception; void save(Snapshot data) throws Exception; }
    private final Store store;
    private Snapshot state;
    public Inventory(Store store) throws Exception {
        this.store=store;state=store.load();
        if(state==null){
            Map<Integer,Product> seeded=new TreeMap<>();
            seeded.put(1,new Product(1,"Wireless keyboard",149900,18,"Peripherals","Demo electronics",5));
            seeded.put(2,new Product(2,"USB-C hub",219900,12,"Accessories","Demo electronics",5));
            seeded.put(3,new Product(3,"Desk lamp",129900,8,"Workspace","Demo home office",5));
            seeded.put(4,new Product(4,"Laptop stand",99900,5,"Workspace","Demo home office",5));
            state=new Snapshot(seeded,new TreeMap<>(),1);store.save(state);
        }
    }
    public synchronized Snapshot snapshot(){return new Snapshot(new TreeMap<>(state.products()),new TreeMap<>(state.orders()),state.nextId());}
    private void commit(Snapshot next) throws Exception {store.save(next);state=next;}
    // Lock covers validation, stock decrement, persisted commit and publication.
    public synchronized Order createOrder(Map<Integer,Integer> cart) throws Exception {
        if(cart.isEmpty()||cart.size()>50)throw new IllegalArgumentException("Choose 1–50 items.");
        Snapshot next=snapshot();List<Line> lines=new ArrayList<>();long total=0;
        for(var entry:cart.entrySet()){
            int qty=entry.getValue();Product p=next.products().get(entry.getKey());
            if(p==null)throw new IllegalArgumentException("Unknown product.");
            if(qty<=0||qty>1000)throw new IllegalArgumentException("Quantity must be 1–1000.");
            if(qty>p.stock())throw new IllegalArgumentException("Insufficient stock for "+p.name()+".");
            total=Math.addExact(total,Math.multiplyExact(p.pricePaise(),qty));
            lines.add(new Line(p.id(),p.name(),qty,p.pricePaise()));
            next.products().put(p.id(),p.withStock(p.stock()-qty));
        }
        Order order=new Order(next.nextId(),lines,total,"PLACED",java.time.Instant.now().toString());
        next.orders().put(order.id(),order);
        commit(new Snapshot(next.products(),next.orders(),Math.addExact(next.nextId(),1)));return order;
    }
    public synchronized void transition(int id,String action) throws Exception {
        Snapshot next=snapshot();Order order=next.orders().get(id);
        if(order==null)throw new IllegalArgumentException("Unknown order.");
        if(!order.status().equals("PLACED"))throw new IllegalArgumentException("Only placed orders can change status.");
        if(action.equals("CANCELLED")){
            for(Line line:order.items()){
                Product p=next.products().get(line.productId());
                next.products().put(p.id(),p.withStock(Math.addExact(p.stock(),line.qty())));
            }
        } else if(!action.equals("FULFILLED"))throw new IllegalArgumentException("Unsupported status.");
        next.orders().put(id,order.withStatus(action));commit(next);
    }
    public synchronized void restock(int id,int qty) throws Exception {
        if(qty<=0||qty>10000)throw new IllegalArgumentException("Restock must be 1–10000.");
        Snapshot next=snapshot();Product p=next.products().get(id);
        if(p==null)throw new IllegalArgumentException("Unknown product.");
        next.products().put(id,p.withStock(Math.addExact(p.stock(),qty)));commit(next);
    }
    public synchronized void addProduct(String name,long price,int stock) throws Exception {
        name=name.strip();
        if(name.isEmpty()||name.length()>100||price<=0||price>100000000L||stock<0||stock>10000)throw new IllegalArgumentException("Invalid product name, price or stock.");
        Snapshot next=snapshot();int id=Math.addExact(next.products().keySet().stream().mapToInt(i->i).max().orElse(0),1);
        next.products().put(id,new Product(id,name,price,stock));commit(next);
    }
    public synchronized void editProduct(int id,String name,long price) throws Exception {
        name=name.strip();
        if(name.isEmpty()||name.length()>100||price<=0||price>100000000L)throw new IllegalArgumentException("Invalid product name or price.");
        Snapshot next=snapshot();Product p=next.products().get(id);
        if(p==null)throw new IllegalArgumentException("Unknown product.");
        next.products().put(id,p.withPriceName(name,price));commit(next);
    }
    public synchronized void updateCatalog(int id,String category,String supplier,int reorderPoint) throws Exception {
        category=category.strip();supplier=supplier.strip();
        if(category.isEmpty()||category.length()>80||supplier.isEmpty()||supplier.length()>100||reorderPoint<0||reorderPoint>10000)
            throw new IllegalArgumentException("Invalid category, supplier or reorder point.");
        Snapshot next=snapshot();Product p=next.products().get(id);
        if(p==null)throw new IllegalArgumentException("Unknown product.");
        next.products().put(id,new Product(id,p.name(),p.pricePaise(),p.stock(),category,supplier,reorderPoint));commit(next);
    }
    public static final class FileStore implements Store {
        private final Path path;
        public FileStore(Path path){this.path=path.toAbsolutePath();}
        private static String enc(String s){return Base64.getUrlEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));}
        private static String dec(String s){return new String(Base64.getUrlDecoder().decode(s),StandardCharsets.UTF_8);}
        public Snapshot load() throws IOException {
            if(!Files.exists(path))return null;
            Map<Integer,Product> products=new TreeMap<>();Map<Integer,Order> orders=new TreeMap<>();
            List<String> rows=Files.readAllLines(path,StandardCharsets.UTF_8);
            int id=Integer.parseInt(rows.get(0));
            for(String row:rows.subList(1,rows.size())){
                String[] t=row.split("\t",-1);
                if(t[0].equals("P")){int pid=Integer.parseInt(t[1]);products.put(pid,t.length>=8?new Product(pid,dec(t[2]),Long.parseLong(t[3]),Integer.parseInt(t[4]),dec(t[5]),dec(t[6]),Integer.parseInt(t[7])):new Product(pid,dec(t[2]),Long.parseLong(t[3]),Integer.parseInt(t[4])));}
                else if(t[0].equals("O")){
                    int oid=Integer.parseInt(t[1]);List<Line> items=new ArrayList<>();
                    for(String part:t[5].split(";")){String[] a=part.split(",",-1);items.add(new Line(Integer.parseInt(a[0]),dec(a[1]),Integer.parseInt(a[2]),Long.parseLong(a[3])));}
                    orders.put(oid,new Order(oid,items,Long.parseLong(t[2]),t[3],t[4]));
                } else throw new IOException("Invalid inventory file.");
            }return new Snapshot(products,orders,id);
        }
        public void save(Snapshot data) throws IOException {
            Files.createDirectories(path.getParent());
            Path temp=Files.createTempFile(path.getParent(),"inventory-",".tmp");
            try {
                List<String> rows=new ArrayList<>();rows.add(""+data.nextId());
                for(Product p:data.products().values())rows.add("P\t"+p.id()+"\t"+enc(p.name())+"\t"+p.pricePaise()+"\t"+p.stock()+"\t"+enc(p.category())+"\t"+enc(p.supplier())+"\t"+p.reorderPoint());
                for(Order o:data.orders().values()){
                    String items=o.items().stream().map(l->l.productId()+","+enc(l.name())+","+l.qty()+","+l.pricePaise()).collect(Collectors.joining(";"));
                    rows.add("O\t"+o.id()+"\t"+o.totalPaise()+"\t"+o.status()+"\t"+o.created()+"\t"+items);
                }
                Files.write(temp,rows,StandardCharsets.UTF_8);
                Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally {Files.deleteIfExists(temp);}
        }
    }

    // Actual SQLite adapter, invoked with argument-safe ProcessBuilder (no shell).
    // Python's standard sqlite3 module removes the need for a JDBC download.
    public static final class SqliteStore implements Store {
        private final Path database;
        private final String executable;
        public SqliteStore(Path path){database=path.toAbsolutePath();executable=System.getenv().getOrDefault("STOCKPILOT_PYTHON","python");}
        private void run(String mode,Path snapshot,Path log) throws Exception {
            Process process=new ProcessBuilder(executable,Path.of("sqlite_store.py").toAbsolutePath().toString(),
                mode,database.toString(),snapshot.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                if(!process.waitFor(30,TimeUnit.SECONDS)){
                    process.destroyForcibly();process.waitFor();throw new IOException("SQLite adapter timed out.");
                }
                if(process.exitValue()!=0)throw new IOException("SQLite adapter failed: "+Files.readString(log));
            } finally {if(process.isAlive())process.destroyForcibly();}
        }
        public String movements() throws Exception {
            Path temp=Files.createTempDirectory("stockpilot-movements");
            try {Path f=temp.resolve("movements.json");run("movements",f,temp.resolve("adapter.log"));return Files.readString(f,StandardCharsets.UTF_8);}
            finally {Files.deleteIfExists(temp.resolve("movements.json"));Files.deleteIfExists(temp.resolve("adapter.log"));Files.deleteIfExists(temp);}
        }
        public Snapshot load() throws Exception {
            Path temp=Files.createTempDirectory("stockpilot-load");
            try {Path f=temp.resolve("snapshot.tsv");run("load",f,temp.resolve("adapter.log"));return new FileStore(f).load();}
            finally {Files.deleteIfExists(temp.resolve("snapshot.tsv"));Files.deleteIfExists(temp.resolve("adapter.log"));Files.deleteIfExists(temp);}
        }
        public void save(Snapshot data) throws Exception {
            Path temp=Files.createTempDirectory("stockpilot-save");
            try {Path f=temp.resolve("snapshot.tsv");new FileStore(f).save(data);run("save",f,temp.resolve("adapter.log"));}
            finally {Files.deleteIfExists(temp.resolve("snapshot.tsv"));Files.deleteIfExists(temp.resolve("adapter.log"));Files.deleteIfExists(temp);}
        }
    }
}
