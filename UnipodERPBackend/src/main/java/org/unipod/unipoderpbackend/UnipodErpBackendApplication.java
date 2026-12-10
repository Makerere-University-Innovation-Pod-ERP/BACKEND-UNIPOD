package org.unipod.unipoderpbackend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class UnipodErpBackendApplication {


    
    public static void main(String[] args) {
        SpringApplication.run(UnipodErpBackendApplication.class, args);
    }

}
