package pet.project;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class PasteServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PasteServiceApplication.class, args);
    }
}
