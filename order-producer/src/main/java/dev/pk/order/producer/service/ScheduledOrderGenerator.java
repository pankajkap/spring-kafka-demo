package dev.pk.order.producer.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Optional scheduled generator that seeds reference data on startup and periodically
 * publishes random orders and payments when {@code application.producer.scheduled.enabled=true}.
 */
@Component
@ConditionalOnProperty(name = "application.producer.scheduled.enabled", havingValue = "true")
public class ScheduledOrderGenerator {

    private static final Logger log = LoggerFactory.getLogger(ScheduledOrderGenerator.class);

    private final OrderEventProducer producer;

    /**
     * Creates a new scheduled generator backed by the given producer service.
     *
     * @param producer service used to seed reference data and publish orders/payments
     */
    public ScheduledOrderGenerator(OrderEventProducer producer) {
        this.producer = producer;
    }

    /**
     * Seeds sample customers and products once the application is ready.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void seedOnStartup() {
        OrderEventProducer.SeedResult result = producer.seedReferenceData();
        log.info("Seeded {} customers and {} products on startup",
                result.customersPublished(), result.productsPublished());
    }

    /**
     * Publishes a random order and payment at the configured fixed delay, occasionally
     * backdating event timestamps by 3 to 12 seconds to exercise window grace periods.
     */
    @Scheduled(fixedDelayString = "${application.producer.scheduled.interval-ms:2500}")
    public void generate() {
        // Inject occasional out-of-order timestamps (up to 12s late) to exercise window grace periods.
        Instant eventTime = ThreadLocalRandom.current().nextInt(100) < 15
                ? Instant.now().minusSeconds(ThreadLocalRandom.current().nextLong(3, 13))
                : Instant.now();
        producer.publishRandomOrderAndPayment(eventTime);
    }
}
