package dev.pk.kstreams.windowing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Kafka Streams windowing demo application.
 */
@SpringBootApplication
public class WindowingApplication {

    /**
     * Starts the Spring Boot application.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(WindowingApplication.class, args);
    }
}
