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

    private static final String AVRO_SERIALIZABLE_PACKAGES_PROPERTY =
            "org.apache.avro.SERIALIZABLE_PACKAGES";
    private static final String AVRO_SERIALIZABLE_PACKAGES_DEFAULT = "dev.pk.order.avro";

    /**
     * Starts the Spring Boot application.
     *
     * <p>Defaults {@code org.apache.avro.SERIALIZABLE_PACKAGES} to {@code dev.pk.order.avro} when
     * unset so launching {@code main} directly (for example from an IDE or {@code java -jar})
     * satisfies Avro 1.12.2's class security validator.
     *
     * @param args command-line arguments passed to the application
     */
    public static void main(String[] args) {
        if (System.getProperty(AVRO_SERIALIZABLE_PACKAGES_PROPERTY) == null) {
            System.setProperty(
                    AVRO_SERIALIZABLE_PACKAGES_PROPERTY, AVRO_SERIALIZABLE_PACKAGES_DEFAULT);
        }
        SpringApplication.run(OrderProducerApplication.class, args);
    }
}
