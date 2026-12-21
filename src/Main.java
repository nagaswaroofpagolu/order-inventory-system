import com.sun.net.httpserver.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Executors;

public class Main {
    private static String q(String s){
        StringBuilder b=new StringBuilder("\"");
        for(char c:s.toCharArray()){switch(c){case '"'->b.append("\\\"");case '\\'->b.append("\\\\");case '\n'->b.append("\\n");case '\r'->b.append("\\r");case '\t'->b.append("\\t");default->{if(c<32)b.append(String.format("\\u%04x",(int)c));else b.append(c);}}}
        return b.append('"').toString();
    }
    private static String data(Inventory.Snapshot snapshot){
        StringJoiner products=new StringJoiner(",","[","]"),orders=new StringJoiner(",","[","]");
        for(var p:snapshot.products().values())products.add("{\"id\":"+p.id()+",\"name\":"+q(p.name())+",\"pricePaise\":"+p.pricePaise()+",\"stock\":"+p.stock()+",\"category\":"+q(p.category())+",\"supplier\":"+q(p.supplier())+",\"reorderPoint\":"+p.reorderPoint()+"}");
        for(var o:snapshot.orders().values()){
            StringJoiner lines=new StringJoiner(",","[","]");
            for(var l:o.items())lines.add("{\"id\":"+l.productId()+",\"name\":"+q(l.name())+",\"qty\":"+l.qty()+",\"pricePaise\":"+l.pricePaise()+"}");
            orders.add("{\"id\":"+o.id()+",\"items\":"+lines+",\"totalPaise\":"+o.totalPaise()+",\"status\":"+q(o.status())+",\"created\":"+q(o.created())+"}");
        }
        return "{\"products\":"+products+",\"orders\":"+orders+"}";
    }
    private static Map<String,String> form(HttpExchange e) throws IOException {
        byte[] bytes=e.getRequestBody().readNBytes(32769);
        if(bytes.length>32768)throw new IllegalArgumentException("Request too large.");
        Map<String,String> m=new HashMap<>();
        if(bytes.length==0)return m;
        for(String pair:new String(bytes,StandardCharsets.UTF_8).split("&")){
            String[] p=pair.split("=",2);
            if(p.length!=2)throw new IllegalArgumentException("Invalid form.");
            String key=URLDecoder.decode(p[0],StandardCharsets.UTF_8);
            if(m.put(key,URLDecoder.decode(p[1],StandardCharsets.UTF_8))!=null)throw new IllegalArgumentException("Duplicate field.");
        }return m;
    }
    private static void reply(HttpExchange e,int status,String type,byte[] body) throws IOException{
        e.getResponseHeaders().set("Content-Type",type);
        e.getResponseHeaders().set("Cache-Control","no-store");
        e.getResponseHeaders().set("X-Frame-Options","DENY");
        e.getResponseHeaders().set("Referrer-Policy","no-referrer");
        e.getResponseHeaders().set("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self'; frame-ancestors 'none'");
        e.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        e.sendResponseHeaders(status,body.length);
        try(OutputStream out=e.getResponseBody()){out.write(body);}
    }
    private static void json(HttpExchange e,int status,String text)throws IOException{reply(e,status,"application/json; charset=utf-8",text.getBytes(StandardCharsets.UTF_8));}
    private static String token(HttpExchange e){
        List<String> headers=e.getRequestHeaders().getOrDefault("Cookie",List.of());
        for(String h:headers)for(String part:h.split(";")){
            String[] p=part.strip().split("=",2);
            if(p.length==2&&p[0].equals("stockpilot_session"))return p[1];
        }
        return null;
    }
    private static void cookie(HttpExchange e,String token,int seconds){
        e.getResponseHeaders().add("Set-Cookie","stockpilot_session="+token+"; Path=/; HttpOnly; SameSite=Strict; Max-Age="+seconds);
    }
    public static void main(String[] args)throws Exception{
        int port=args.length>0?Integer.parseInt(args[0]):8003;
        boolean fileMode=args.length>1&&args[1].equals("file");
        // A separate data directory lets integration tests use disposable databases
        // without making that directory the working directory of a Windows process.
        Path dataDir=Path.of(System.getenv().getOrDefault("STOCKPILOT_DATA_DIR","data")).toAbsolutePath().normalize();
        Path storage=dataDir.resolve(fileMode?"inventory.tsv":"inventory.db");
        Files.createDirectories(storage.toAbsolutePath().getParent());
        // Multiple processes must never maintain separate in-memory snapshots for one store.
        FileChannel channel=FileChannel.open(Path.of(storage.toString()+".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        FileLock lock=channel.tryLock();
        if(lock==null){channel.close();throw new IOException("A StockPilot server is already using this database.");}
        Runtime.getRuntime().addShutdownHook(new Thread(()->{try{lock.release();channel.close();}catch(IOException ignored){}}));
        Inventory.Store store=fileMode?new Inventory.FileStore(storage):new Inventory.SqliteStore(storage);
        Inventory inventory=new Inventory(store);
        Auth auth=new Auth();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),0);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/",e->{
            try{
                String path=e.getRequestURI().getPath(),method=e.getRequestMethod();
                String host=e.getRequestHeaders().getFirst("Host");
                if(!Objects.equals(host,"127.0.0.1:"+port)&&!Objects.equals(host,"localhost:"+port)){
                    json(e,400,"{\"error\":\"Unexpected Host header.\"}");return;
                }
                String sessionToken=token(e);Auth.Session session=auth.get(sessionToken);
                if(method.equals("GET")&&path.equals("/api/session")){
                    json(e,200,session==null?"{\"role\":null}":"{\"role\":"+q(session.role())+"}");return;
                }
                if(method.equals("GET")&&path.equals("/api/state")){
                    if(session==null){json(e,401,"{\"error\":\"Sign in first.\"}");return;}
                    json(e,200,data(inventory.snapshot()));return;
                }
                if(method.equals("GET")&&path.equals("/api/movements")){
                    if(session==null){json(e,401,"{\"error\":\"Sign in first.\"}");return;}
                    if(!session.role().equals("admin")){json(e,403,"{\"error\":\"Only admin can view stock movements.\"}");return;}
                    if(store instanceof Inventory.SqliteStore sql){json(e,200,sql.movements());return;}
                    json(e,200,"[]");return;
                }
                if(method.equals("POST")&&path.startsWith("/api/")){
                    // Local-only demo, refuse cross-origin browser requests.
                    String origin=e.getRequestHeaders().getFirst("Origin");
                    if(origin!=null&&!origin.equals("http://127.0.0.1:"+port)&&!origin.equals("http://localhost:"+port)){json(e,403,"{\"error\":\"Origin rejected\"}");return;}
                    Map<String,String> f=form(e);
                    if(path.equals("/api/login")){
                        String current=auth.login(f.get("username"),f.get("password"));
                        if(current==null){json(e,401,"{\"error\":\"Incorrect username or password.\"}");return;}
                        auth.logout(sessionToken);cookie(e,current,1800);json(e,200,"{\"role\":"+q(auth.get(current).role())+"}");return;
                    }
                    if(path.equals("/api/logout")){auth.logout(sessionToken);cookie(e,"",0);json(e,200,"{\"role\":null}");return;}
                    if(session==null){json(e,401,"{\"error\":\"Sign in first.\"}");return;}
                    if(Set.of("/api/products","/api/edit","/api/restock","/api/catalog").contains(path)&&!session.role().equals("admin")){
                        json(e,403,"{\"error\":\"Only admin can manage inventory.\"}");return;
                    }
                    switch(path){
                        case "/api/orders"->{Map<Integer,Integer> cart=new TreeMap<>();for(var v:f.entrySet())cart.put(Integer.parseInt(v.getKey()),Integer.parseInt(v.getValue()));inventory.createOrder(cart);}
                        case "/api/status"->inventory.transition(Integer.parseInt(f.get("id")),f.get("status"));
                        case "/api/restock"->inventory.restock(Integer.parseInt(f.get("id")),Integer.parseInt(f.get("qty")));
                        case "/api/edit"->inventory.editProduct(Integer.parseInt(f.get("id")),f.getOrDefault("name",""),new BigDecimal(f.get("price")).movePointRight(2).longValueExact());
                        case "/api/catalog"->inventory.updateCatalog(Integer.parseInt(f.get("id")),f.getOrDefault("category",""),f.getOrDefault("supplier",""),Integer.parseInt(f.get("reorderPoint")));
                        case "/api/products"->inventory.addProduct(f.getOrDefault("name",""),new BigDecimal(f.get("price")).movePointRight(2).longValueExact(),Integer.parseInt(f.get("stock")));
                        default->{json(e,404,"{\"error\":\"Unknown endpoint\"}");return;}
                    }
                    json(e,200,data(inventory.snapshot()));return;
                }
                if(!method.equals("GET")){json(e,405,"{\"error\":\"Method not allowed\"}");return;}
                String filename=switch(path){case "/"->"index.html";case "/style.css"->"style.css";case "/app.js"->"app.js";default->null;};
                if(filename==null){json(e,404,"{\"error\":\"Not found\"}");return;}
                String type=filename.endsWith(".html")?"text/html":filename.endsWith(".css")?"text/css":"text/javascript";
                reply(e,200,type+"; charset=utf-8",Files.readAllBytes(Path.of("static",filename)));
            }catch(IllegalStateException ex){json(e,429,"{\"error\":"+q(ex.getMessage())+"}");}
            catch(IllegalArgumentException|ArithmeticException|NullPointerException ex){json(e,400,"{\"error\":"+q(ex.getMessage()==null?"Invalid input.":ex.getMessage())+"}");}
            catch(Exception ex){System.err.println(ex);json(e,500,"{\"error\":\"Operation could not be persisted.\"}");}
            finally{e.close();}
        });
        server.start();System.out.println("StockPilot: http://127.0.0.1:"+port);
    }
}
