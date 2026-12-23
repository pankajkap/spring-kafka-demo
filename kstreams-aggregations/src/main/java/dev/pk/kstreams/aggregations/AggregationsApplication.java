package dev.pk.kstreams.aggregations;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Kafka Streams order aggregations service.
 */
@SpringBootApplication
public class AggregationsApplication {

    private static final String AVRO_SERIALIZABLE_PACKAGES_PROPERTY =
            "org.apache.avro.SERIALIZABLE_PACKAGES";
    private static final String AVRO_SERIALIZABLE_PACKAGES_DEFAULT = "dev.pk.order.avro";

    /**
     * Starts the order aggregations Kafka Streams application.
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
        SpringApplication.run(AggregationsApplication.class, args);
    }
}
