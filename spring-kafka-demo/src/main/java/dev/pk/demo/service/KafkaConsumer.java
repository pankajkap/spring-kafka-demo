package dev.pk.demo.service;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

/**
 * Listens to the configured Kafka topic and retains the most recently consumed record.
 */
@Service
public class KafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumer.class);
    private ConsumerRecord<String, String> lastConsumerRecord;

    /**
     * Records and logs each incoming Kafka message from the configured topic.
     *
     * @param consumerRecord record received from Kafka
     * @throws InterruptedException declared by the listener signature
     */
    @KafkaListener(topics = "${application.kafka.topic.name}")
    public void consume(ConsumerRecord<String, String> consumerRecord) throws InterruptedException {
        lastConsumerRecord = consumerRecord;
        log.info("Consumed, Key: {}, Value: {}", consumerRecord.key(), consumerRecord.value());
    }

    /**
     * Returns the most recently consumed Kafka record.
     *
     * @return the last consumed record, or {@code null} if none has been received yet
     */
    public ConsumerRecord<String, String> getLastConsumerRecord() {
        return lastConsumerRecord;
    }
}