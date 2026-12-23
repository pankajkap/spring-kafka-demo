package dev.pk.order.producer;

import dev.pk.order.producer.config.KafkaTopicsProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Boot entry point for the order producer service.
 *
 * <p>Enables scheduled event generation and binds {@link KafkaTopicsProperties}.
 */
@EnableScheduling
@SpringBootApplication
@EnableConfigurationProperties(KafkaTopicsProperties.class)
public class OrderProducerApplication {

    /**
     * Starts the Spring Boot application.
     *
     * @param args command-line arguments passed to the application
     */
    public static void main(String[] args) {
        SpringApplication.run(OrderProducerApplication.class, args);
    }
}
