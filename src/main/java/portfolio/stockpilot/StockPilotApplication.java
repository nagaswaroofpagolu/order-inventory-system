package portfolio.stockpilot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class StockPilotApplication {
    public static void main(String[] args) { SpringApplication.run(StockPilotApplication.class,args); }
    @Bean ApplicationRunner seed(CommerceService service) { return args -> service.initialize(); }
    @Bean Auth auth() { return new Auth(); }
}
