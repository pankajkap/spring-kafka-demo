package dev.pk.order.producer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties binding Kafka topic names under {@code application.kafka.topics}.
 *
 * @param orders topic receiving {@code Order} events (and raw poison-pill records)
 * @param payments topic receiving {@code PaymentEvent} records
 * @param customers compacted reference topic for {@code Customer} records
 * @param products compacted reference topic for {@code Product} records
 */
@ConfigurationProperties(prefix = "application.kafka.topics")
public record KafkaTopicsProperties(
        String orders,
        String payments,
        String customers,
        String products
) {}
