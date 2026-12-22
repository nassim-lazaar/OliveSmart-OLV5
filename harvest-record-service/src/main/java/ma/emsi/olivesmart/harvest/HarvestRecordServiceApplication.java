package ma.emsi.olivesmart.harvest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication
@EnableFeignClients
public class HarvestRecordServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(HarvestRecordServiceApplication.class, args);
    }
}
