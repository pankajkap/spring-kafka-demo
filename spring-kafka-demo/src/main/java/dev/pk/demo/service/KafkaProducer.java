package dev.pk.demo.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Produces string key-value messages to Kafka topics using {@link KafkaTemplate}.
 */
@Service
public class KafkaProducer {

    private static final Logger log = LoggerFactory.getLogger(KafkaProducer.class);

    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * Creates a producer backed by the given {@link KafkaTemplate}.
     *
     * @param kafkaTemplate template used to publish messages to Kafka
     */
    public KafkaProducer(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    /**
     * Sends a message with the specified key and value to the given Kafka topic and logs the send.
     *
     * @param topicName target Kafka topic name
     * @param key message key
     * @param value message payload
     */
    void send(String topicName, String key, String value) {
        kafkaTemplate.send(topicName, key, value);
        log.info("Produced Message to Topic: {} with key: {}, value: {}", topicName, key, value);
    }

}