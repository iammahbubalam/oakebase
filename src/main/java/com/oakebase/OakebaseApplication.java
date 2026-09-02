package com.oakebase;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
// Needed for SessionPruner. Without it the @Scheduled method is never invoked and nothing says so
// — the annotation compiles, the bean exists, and the table simply keeps growing.
@EnableScheduling
public class OakebaseApplication {

    public static void main(String[] args) {
        SpringApplication.run(OakebaseApplication.class, args);
    }
}
