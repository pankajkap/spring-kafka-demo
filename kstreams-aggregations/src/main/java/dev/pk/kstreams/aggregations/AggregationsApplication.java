package dev.pk.kstreams.aggregations;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Kafka Streams order aggregations service.
 */
@SpringBootApplication
public class AggregationsApplication {

    /**
     * Starts the order aggregations Kafka Streams application.
     *
     * @param args command-line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(AggregationsApplication.class, args);
    }
}
