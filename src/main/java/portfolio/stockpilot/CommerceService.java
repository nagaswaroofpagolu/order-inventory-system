package portfolio.stockpilot;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Statement;

@Service
public class CommerceService {
    public record Product(int id,String name,long pricePaise,int stock,String category,String supplier,int reorderPoint) {}
    public record Line(int id,String name,int qty,long pricePaise) {}
    public record Order(int id,List<Line> items,long totalPaise,String status,String created) {}
    public record State(List<Product> products,List<Order> orders) {}
    public record Movement(long id,String productName,String reason,int delta,int stockAfter,String created) {}
    private final JdbcTemplate db;
    public CommerceService(JdbcTemplate db){this.db=db;}
    private void lock(){ db.queryForObject("SELECT id FROM portfolio_meta WHERE id=1 FOR UPDATE",Integer.class); }
    private static String now(){return Instant.now().toString();}
    private void movement(Product p,String reason,int delta,int balance){
        db.update("INSERT INTO stock_movements(product_id,product_name,reason,delta,stock_after,created) VALUES(?,?,?,?,?,?)",p.id,p.name,reason,delta,balance,now());
    }
    private Product product(int id){
        return db.query("SELECT * FROM products WHERE id=?", (rs,n)-> new Product(rs.getInt("id"),rs.getString("name"),rs.getLong("price_paise"),rs.getInt("stock"),rs.getString("category"),rs.getString("supplier"),rs.getInt("reorder_point")),id).stream().findFirst().orElseThrow(()->new IllegalArgumentException("Unknown product."));
    }
    private int insert(String sql,Object... args){
        var key=new GeneratedKeyHolder();
        db.update(c->{var stmt=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)stmt.setObject(i+1,args[i]);return stmt;},key);
        return Objects.requireNonNull(key.getKey()).intValue();
    }
    @Transactional public void initialize(){
        lock();
        if(Boolean.TRUE.equals(db.queryForObject("SELECT initialized FROM portfolio_meta WHERE id=1",Boolean.class)))return;
        seed("Wireless keyboard",149900,18,"Peripherals","Demo electronics");
        seed("USB-C hub",219900,12,"Accessories","Demo electronics");
        seed("Desk lamp",129900,8,"Workspace","Demo home office");
        seed("Laptop stand",99900,5,"Workspace","Demo home office");
        db.update("UPDATE portfolio_meta SET initialized=TRUE WHERE id=1");
    }
    private void seed(String name,long price,int stock,String category,String supplier){
        int id=insert("INSERT INTO products(name,price_paise,stock,category,supplier,reorder_point) VALUES(?,?,?,?,?,5)",name,price,stock,category,supplier);
        movement(product(id),"Opening stock",stock,stock);
    }
    private List<Line> lines(int id){
        return db.query("SELECT product_id,name,qty,price_paise FROM order_lines WHERE order_id=? ORDER BY line_no",(rs,n)->new Line(rs.getInt(1),rs.getString(2),rs.getInt(3),rs.getLong(4)),id);
    }
    @Transactional(readOnly=true) public State state(){return snapshot();}
    private State snapshot(){
        var products=db.query("SELECT * FROM products ORDER BY id",(rs,n)->new Product(rs.getInt("id"),rs.getString("name"),rs.getLong("price_paise"),rs.getInt("stock"),rs.getString("category"),rs.getString("supplier"),rs.getInt("reorder_point")));
        var metadata=db.query("SELECT id,total_paise,status,created FROM orders ORDER BY id",(rs,n)->new Order(rs.getInt(1),List.of(),rs.getLong(2),rs.getString(3),rs.getString(4)));
        return new State(products,metadata.stream().map(o->new Order(o.id,lines(o.id),o.totalPaise,o.status,o.created)).toList());
    }
    @Transactional(readOnly=true) public List<Movement> movements(){
        return db.query("SELECT id,product_name,reason,delta,stock_after,created FROM stock_movements ORDER BY id DESC LIMIT 1000",(rs,n)->new Movement(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getInt(5),rs.getString(6)));
    }
    private static String required(Map<String,String> f,String key,int length){String s=f.getOrDefault(key,"").strip();if(s.isEmpty()||s.length()>length)throw new IllegalArgumentException("Invalid "+key+".");return s;}
    private static int number(Map<String,String> f,String key,int min,int max){int v=Integer.parseInt(f.getOrDefault(key,""));if(v<min||v>max)throw new IllegalArgumentException("Invalid "+key+".");return v;}
    private static long price(Map<String,String> f){long p=new BigDecimal(required(f,"price",32)).movePointRight(2).longValueExact();if(p<=0||p>100000000L)throw new IllegalArgumentException("Invalid price.");return p;}
    @Transactional public State change(String action,Map<String,String> f){
        // All writes serialize through a database lock across application instances.
        // Validation, order/lines, product quantities and ledger commit or roll back together.
        lock();
        switch(action){
            case "products" -> {
                int stock=number(f,"stock",0,10000);
                int id=insert("INSERT INTO products(name,price_paise,stock) VALUES(?,?,?)",required(f,"name",100),price(f),stock);
                movement(product(id),"Opening stock",stock,stock);
            }
            case "edit" -> {int id=number(f,"id",1,Integer.MAX_VALUE);product(id);db.update("UPDATE products SET name=?,price_paise=? WHERE id=?",required(f,"name",100),price(f),id);}
            case "catalog" -> {int id=number(f,"id",1,Integer.MAX_VALUE);product(id);db.update("UPDATE products SET category=?,supplier=?,reorder_point=? WHERE id=?",required(f,"category",80),required(f,"supplier",100),number(f,"reorderPoint",0,10000),id);}
            case "restock" -> {
                Product p=product(number(f,"id",1,Integer.MAX_VALUE));int qty=number(f,"qty",1,10000),balance=Math.addExact(p.stock,qty);
                db.update("UPDATE products SET stock=? WHERE id=?",balance,p.id);movement(p,"Restock",qty,balance);
            }
            case "orders" -> create(f);
            case "status" -> transition(number(f,"id",1,Integer.MAX_VALUE),required(f,"status",16));
            default -> throw new IllegalArgumentException("Unknown operation.");
        }
        return snapshot();
    }
    private void create(Map<String,String> cart){
        if(cart.isEmpty()||cart.size()>50)throw new IllegalArgumentException("Choose 1–50 items.");
        SortedMap<Integer,Integer> quantities=new TreeMap<>();
        for(var pair:cart.entrySet()){
            int id=Integer.parseInt(pair.getKey()),qty=Integer.parseInt(pair.getValue());
            if(id<1||qty<1||qty>1000||quantities.put(id,qty)!=null)throw new IllegalArgumentException("Invalid product or quantity.");
        }
        List<Product> products=new ArrayList<>();long total=0;
        for(var pair:quantities.entrySet()){
            Product p=product(pair.getKey());int qty=pair.getValue();
            if(qty>p.stock)throw new IllegalArgumentException("Insufficient stock for "+p.name+".");
            total=Math.addExact(total,Math.multiplyExact(p.pricePaise,qty));products.add(p);
        }
        int order=insert("INSERT INTO orders(total_paise,status,created) VALUES(?,'PLACED',?)",total,now());int line=0;
        for(Product p:products){
            int qty=quantities.get(p.id),balance=p.stock-qty;
            db.update("INSERT INTO order_lines(order_id,line_no,product_id,name,qty,price_paise) VALUES(?,?,?,?,?,?)",order,++line,p.id,p.name,qty,p.pricePaise);
            db.update("UPDATE products SET stock=? WHERE id=?",balance,p.id);movement(p,"Order placed",-qty,balance);
        }
    }
    private void transition(int id,String status){
        var existing=db.query("SELECT status FROM orders WHERE id=?",(rs,n)->rs.getString(1),id);
        if(existing.isEmpty())throw new IllegalArgumentException("Unknown order.");
        if(!"PLACED".equals(existing.getFirst()))throw new IllegalArgumentException("Only placed orders can change status.");
        if(!Set.of("CANCELLED","FULFILLED").contains(status))throw new IllegalArgumentException("Unsupported status.");
        if(status.equals("CANCELLED"))for(Line l:lines(id)){
            Product p=product(l.id);int balance=Math.addExact(p.stock,l.qty);
            db.update("UPDATE products SET stock=? WHERE id=?",balance,p.id);movement(p,"Order cancelled",l.qty,balance);
        }
        db.update("UPDATE orders SET status=? WHERE id=?",status,id);
    }
}
