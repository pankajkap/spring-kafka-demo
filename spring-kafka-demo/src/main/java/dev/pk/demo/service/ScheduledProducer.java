package dev.pk.demo.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Periodically sends sequential sample messages to the configured Kafka topic when
 * {@code application.kafka.scheduled-producer.enabled} is {@code true}.
 */
@Service
@ConditionalOnExpression("${application.kafka.scheduled-producer.enabled:false}")
public class ScheduledProducer {

    private final AtomicInteger i = new AtomicInteger(0);
    private final String topicName;
    private final KafkaProducer kafkaProducer;

    /**
     * Creates a scheduled producer targeting the configured topic.
     *
     * @param topicName target Kafka topic name
     * @param kafkaProducer producer used to send messages
     */
    public ScheduledProducer(@Value("${application.kafka.topic.name}") String topicName, KafkaProducer kafkaProducer) {
        this.topicName = topicName;
        this.kafkaProducer = kafkaProducer;
    }

    /**
     * Publishes a sequential key-value message one second after the previous run completes.
     */
    @Scheduled(timeUnit = TimeUnit.SECONDS, fixedDelay = 1L)
    void send() {
        String key = "key" + i.getAndIncrement();
        String value = "value" + i;
        kafkaProducer.send(topicName, key, value);
    }
}
