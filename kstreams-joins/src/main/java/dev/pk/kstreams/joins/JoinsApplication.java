package dev.pk.kstreams.joins;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Kafka Streams joins demo application.
 */
@SpringBootApplication
public class JoinsApplication {

    /**
     * Starts the Spring Boot application.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(JoinsApplication.class, args);
    }
}
