package dev.pk.kstreams.windowing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Kafka Streams windowing demo application.
 */
@SpringBootApplication
public class WindowingApplication {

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
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        if (System.getProperty(AVRO_SERIALIZABLE_PACKAGES_PROPERTY) == null) {
            System.setProperty(
                    AVRO_SERIALIZABLE_PACKAGES_PROPERTY, AVRO_SERIALIZABLE_PACKAGES_DEFAULT);
        }
        SpringApplication.run(WindowingApplication.class, args);
    }
}
