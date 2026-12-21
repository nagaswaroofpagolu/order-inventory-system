package portfolio.stockpilot;

import java.io.IOException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class LocalRequestFilter extends OncePerRequestFilter {
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        res.setHeader("Cache-Control","no-store");res.setHeader("X-Frame-Options","DENY");res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("Referrer-Policy","no-referrer");
        res.setHeader("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self'; frame-ancestors 'none'");
        String host=req.getHeader("Host"),origin=req.getHeader("Origin");
        int port=req.getLocalPort();
        if(!("127.0.0.1:"+port).equals(host)&&!("localhost:"+port).equals(host)){reject(res,400,"Unexpected Host header.");return;}
        if(!req.getMethod().equals("GET")&&origin!=null&&!origin.equals("http://127.0.0.1:"+port)&&!origin.equals("http://localhost:"+port)){reject(res,403,"Origin rejected.");return;}
        chain.doFilter(req,res);
    }
    private static void reject(HttpServletResponse res,int status,String text)throws IOException{
        res.setStatus(status);res.setContentType("application/json;charset=UTF-8");res.getWriter().write("{\"error\":\""+text+"\"}");
    }
}
