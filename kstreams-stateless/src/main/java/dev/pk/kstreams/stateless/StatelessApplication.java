package dev.pk.kstreams.stateless;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the stateless Kafka Streams order-processing service.
 */
@SpringBootApplication
public class StatelessApplication {

    private static final String AVRO_SERIALIZABLE_PACKAGES_PROPERTY =
            "org.apache.avro.SERIALIZABLE_PACKAGES";
    private static final String AVRO_SERIALIZABLE_PACKAGES_DEFAULT = "dev.pk.order.avro";

    /**
     * Starts the stateless Kafka Streams application.
     *
     * <p>Defaults {@code org.apache.avro.SERIALIZABLE_PACKAGES} to {@code dev.pk.order.avro} when
     * unset so launching {@code main} directly (for example from an IDE or {@code java -jar})
     * satisfies Avro 1.12.2's class security validator.
     *
     * @param args command-line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        if (System.getProperty(AVRO_SERIALIZABLE_PACKAGES_PROPERTY) == null) {
            System.setProperty(
                    AVRO_SERIALIZABLE_PACKAGES_PROPERTY, AVRO_SERIALIZABLE_PACKAGES_DEFAULT);
        }
        SpringApplication.run(StatelessApplication.class, args);
    }
}
