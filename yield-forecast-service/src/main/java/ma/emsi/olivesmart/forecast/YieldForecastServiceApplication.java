package ma.emsi.olivesmart.forecast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients
public class YieldForecastServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(YieldForecastServiceApplication.class, args);
    }
}
