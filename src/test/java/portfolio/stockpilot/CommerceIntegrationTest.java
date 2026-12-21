package portfolio.stockpilot;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CommerceIntegrationTest {
    @Autowired CommerceService service;
    @Autowired JdbcTemplate db;
    @Autowired Auth auth;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;
    private Map<String,String> f(String... fields){var map=new LinkedHashMap<String,String>();for(int i=0;i<fields.length;i+=2)map.put(fields[i],fields[i+1]);return map;}
    private int product(int stock){var state=service.change("products",f("name","Test "+UUID.randomUUID(),"price","12.50","stock",""+stock));return state.products().getLast().id();}
    private CommerceService.Product get(int id){return service.state().products().stream().filter(p->p.id()==id).findFirst().orElseThrow();}
    @BeforeEach void dedicatedDatabase(){assertEquals("stockpilot_v4_test",db.queryForObject("SELECT DATABASE()",String.class),"Use only the dedicated test schema.");}
    @Test void orderRollbackAndCancellation(){
        int a=product(5),b=product(1);
        assertThrows(IllegalArgumentException.class,()->service.change("orders",f(""+a,"2",""+b,"3")));
        assertEquals(5,get(a).stock());assertEquals(1,get(b).stock());
        var order=service.change("orders",f(""+a,"2")).orders().getLast();
        assertEquals(2500,order.totalPaise());assertEquals(3,get(a).stock());
        service.change("status",f("id",""+order.id(),"status","CANCELLED"));
        assertEquals(5,get(a).stock());assertThrows(IllegalArgumentException.class,()->service.change("status",f("id",""+order.id(),"status","CANCELLED")));
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order.id()));
        assertEquals(2,service.movements().stream().filter(m->m.reason().equals("Order cancelled")&&m.productName().equals(get(a).name())).findFirst().orElseThrow().delta());
    }
    @Test void catalogAndRestock(){
        int id=product(2);
        service.change("catalog",f("id",""+id,"category","Accessories","supplier","Example supplier","reorderPoint","10"));
        service.change("restock",f("id",""+id,"qty","3"));
        assertEquals("Example supplier",get(id).supplier());assertEquals(10,get(id).reorderPoint());assertEquals(5,get(id).stock());
        assertThrows(IllegalArgumentException.class,()->service.change("products",f("name","Bad","price","-1","stock","3")));
    }
    @Test void concurrentLastItem() throws Exception{
        int id=product(1);ExecutorService pool=Executors.newFixedThreadPool(2);
        Callable<Boolean> buy=()->{try{service.change("orders",f(""+id,"1"));return true;}catch(IllegalArgumentException e){return false;}};
        try{var results=pool.invokeAll(List.of(buy,buy));assertNotEquals(results.get(0).get(),results.get(1).get());assertEquals(0,get(id).stock());}finally{pool.shutdownNow();}
    }
    private HttpResponse<String> call(String path,Map<String,String> form,String token,String origin)throws Exception {
        var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/"+path));
        if(token!=null)req.header("Cookie","stockpilot_session="+token);
        if(origin!=null)req.header("Origin",origin);
        if(form==null)req.GET();else {
            String body=form.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).reduce((a,b)->a+"&"+b).orElse("");
            req.header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return HttpClient.newHttpClient().send(req.build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void httpRolesAndOrigin() throws Exception{
        assertEquals(401,call("state",null,null,null).statusCode());
        assertEquals(401,call("login",f("username","admin","password","wrong"),null,null).statusCode());
        String staff=System.getenv("STOCKPILOT_STAFF_PASSWORD");
        assertNotNull(staff,"Verification script must supply a test-only staff password.");
        var login=call("login",f("username","staff","password",staff),null,null);
        assertEquals(200,login.statusCode());assertEquals("staff",json.readTree(login.body()).get("role").asText());
        String token=login.headers().firstValue("set-cookie").orElseThrow().split(";")[0].split("=",2)[1];
        assertEquals(200,call("state",null,token,null).statusCode());
        assertEquals(403,call("movements",null,token,null).statusCode());
        assertEquals(403,call("restock",f("id","1","qty","1"),token,null).statusCode());
        assertEquals(403,call("orders",f("1","1"),token,"https://foreign.example").statusCode());
        assertEquals(200,call("logout",Map.of(),token,null).statusCode());
        assertEquals(401,call("state",null,token,null).statusCode());
    }
    @Test void fulfillDoesNotDecrementTwice(){
        int p=product(3);var o=service.change("orders",f(""+p,"1")).orders().getLast();
        service.change("status",f("id",""+o.id(),"status","FULFILLED"));
        assertEquals(2,get(p).stock());assertEquals("FULFILLED",db.queryForObject("SELECT status FROM orders WHERE id=?",String.class,o.id()));
    }
}
