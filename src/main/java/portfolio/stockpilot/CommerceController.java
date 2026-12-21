package portfolio.stockpilot;

import java.util.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class CommerceController {
    private final CommerceService service;
    private final Auth auth;
    public CommerceController(CommerceService service,Auth auth){this.service=service;this.auth=auth;}
    private static ResponseEntity<?> error(int status,String message){return ResponseEntity.status(status).body(Map.of("error",message));}
    private static Map<String,Object> role(Auth.Session session){Map<String,Object> data=new HashMap<>();data.put("role",session==null?null:session.role());return data;}
    private static Map<String,String> form(MultiValueMap<String,String> values){
        Map<String,String> form=new HashMap<>();for(var entry:values.entrySet()){if(entry.getValue().size()!=1)throw new IllegalArgumentException("Duplicate field.");form.put(entry.getKey(),entry.getValue().getFirst());}return form;
    }
    private static void cookie(HttpServletResponse res,String value,int maxAge){
        res.addHeader("Set-Cookie",ResponseCookie.from("stockpilot_session",value).httpOnly(true).sameSite("Strict").path("/").maxAge(maxAge).build().toString());
    }
    @GetMapping("/session") public Object session(@CookieValue(name="stockpilot_session",required=false)String token){return role(auth.get(token));}
    @PostMapping("/login") public ResponseEntity<?> login(@RequestParam MultiValueMap<String,String> values,@CookieValue(name="stockpilot_session",required=false)String previous,HttpServletResponse res){
        Map<String,String> f=form(values);String token=auth.login(f.get("username"),f.get("password"));
        if(token==null)return error(401,"Incorrect username or password.");
        auth.logout(previous);cookie(res,token,1800);return ResponseEntity.ok(role(auth.get(token)));
    }
    @PostMapping("/logout") public Object logout(@CookieValue(name="stockpilot_session",required=false)String token,HttpServletResponse res){auth.logout(token);cookie(res,"",0);return role(null);}
    @GetMapping("/state") public ResponseEntity<?> state(@CookieValue(name="stockpilot_session",required=false)String token){
        if(auth.get(token)==null)return error(401,"Sign in first.");return ResponseEntity.ok(service.state());
    }
    @GetMapping("/movements") public ResponseEntity<?> movements(@CookieValue(name="stockpilot_session",required=false)String token){
        Auth.Session session=auth.get(token);if(session==null)return error(401,"Sign in first.");if(!session.role().equals("admin"))return error(403,"Only admin can view stock movements.");return ResponseEntity.ok(service.movements());
    }
    @PostMapping({"/products","/edit","/catalog","/restock","/orders","/status"})
    public ResponseEntity<?> change(jakarta.servlet.http.HttpServletRequest req,@RequestParam MultiValueMap<String,String> values,@CookieValue(name="stockpilot_session",required=false)String token){
        Auth.Session session=auth.get(token);if(session==null)return error(401,"Sign in first.");
        String path=req.getRequestURI();String action=path.substring(path.lastIndexOf('/')+1);
        if(Set.of("products","edit","catalog","restock").contains(action)&&!session.role().equals("admin"))return error(403,"Only admin can manage inventory.");
        return ResponseEntity.ok(service.change(action,form(values)));
    }
    @ExceptionHandler({IllegalArgumentException.class,ArithmeticException.class}) public ResponseEntity<?> invalid(RuntimeException e){return error(400,e instanceof NumberFormatException?"Invalid number.":e.getMessage()==null?"Invalid input.":e.getMessage());}
    @ExceptionHandler(IllegalStateException.class) public ResponseEntity<?> limited(IllegalStateException e){return error(429,"Operation temporarily unavailable. Try again shortly.");}
    @ExceptionHandler(org.springframework.dao.DataAccessException.class) public ResponseEntity<?> dbError(org.springframework.dao.DataAccessException e){return error(500,"Database operation could not be completed.");}
}
