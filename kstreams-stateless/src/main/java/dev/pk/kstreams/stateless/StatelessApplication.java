package dev.pk.kstreams.stateless;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the stateless Kafka Streams order-processing service.
 */
@SpringBootApplication
public class StatelessApplication {

    /**
     * Starts the stateless Kafka Streams application.
     *
     * @param args command-line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(StatelessApplication.class, args);
    }
}
