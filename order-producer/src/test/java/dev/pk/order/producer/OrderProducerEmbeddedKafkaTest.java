package dev.pk.order.producer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pk.order.avro.Customer;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.PaymentStatus;
import dev.pk.order.avro.Product;
import dev.pk.order.producer.config.KafkaTopicsProperties;
import dev.pk.order.producer.service.OrderEventProducer;
import dev.pk.order.producer.service.SampleCatalog;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import io.confluent.kafka.serializers.KafkaAvroDeserializerConfig;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Integration test verifying that {@link OrderEventProducer} serializes and publishes
 * Avro records to embedded Kafka topics using a mock Schema Registry.
 */
@SpringBootTest
@DirtiesContext
@EmbeddedKafka(partitions = 1, topics = {"orders", "payments", "customers", "products"})
class OrderProducerEmbeddedKafkaTest {

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    private OrderEventProducer producer;

    @Autowired
    private KafkaTopicsProperties topics;

    /**
     * Publishes an order, payment, customer, and product record and asserts that all four
     * deserialize cleanly and match the originals.
     *
     * @throws Exception if publishing to Kafka fails or is interrupted
     */
    @Test
    void publishesAvroOrderPaymentAndReferenceDataToEmbeddedKafka() throws Exception {
        Order order = SampleCatalog.randomOrder(Instant.now());
        PaymentEvent payment = SampleCatalog.paymentForOrder(
                order, PaymentStatus.CAPTURED, order.getTotalAmount(), null);
        Customer customer = SampleCatalog.customers().getFirst();
        Product product = SampleCatalog.products().getFirst();

        producer.publishOrder(order).get();
        producer.publishPayment(payment).get();
        producer.publishCustomer(customer).get();
        producer.publishProduct(product).get();

        Map<String, Object> consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafka, "order-producer-test-group", true);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, "mock://order-producer-test");
        consumerProps.put(KafkaAvroDeserializerConfig.SPECIFIC_AVRO_READER_CONFIG, true);

        try (Consumer<String, Object> consumer = new DefaultKafkaConsumerFactory<>(
                consumerProps, new StringDeserializer(), new KafkaAvroDeserializer()).createConsumer()) {
            consumer.subscribe(List.of(topics.orders(), topics.payments(), topics.customers(), topics.products()));

            List<ConsumerRecord<String, Object>> records = pollUntilCount(consumer, 4, Duration.ofSeconds(10));
            assertEquals(4, records.size());

            for (ConsumerRecord<String, Object> record : records) {
                assertNotNull(record.key());
                assertNotNull(record.value());
                if (record.topic().equals(topics.orders())) {
                    assertEquals(order, record.value());
                } else if (record.topic().equals(topics.payments())) {
                    assertEquals(payment, record.value());
                } else if (record.topic().equals(topics.customers())) {
                    assertEquals(customer, record.value());
                } else if (record.topic().equals(topics.products())) {
                    assertEquals(product, record.value());
                }
            }
        }
    }

    private static List<ConsumerRecord<String, Object>> pollUntilCount(
            Consumer<String, Object> consumer, int expected, Duration timeout) {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        List<ConsumerRecord<String, Object>> collected = new java.util.ArrayList<>();
        while (System.currentTimeMillis() < deadline && collected.size() < expected) {
            ConsumerRecords<String, Object> batch = consumer.poll(Duration.ofMillis(250));
            batch.forEach(collected::add);
        }
        assertTrue(collected.size() >= expected,
                "Expected " + expected + " records but received " + collected.size());
        return collected;
    }
}
