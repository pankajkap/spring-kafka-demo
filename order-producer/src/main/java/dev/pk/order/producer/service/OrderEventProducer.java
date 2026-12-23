package dev.pk.order.producer.service;

import dev.pk.order.avro.Customer;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.PaymentStatus;
import dev.pk.order.avro.Product;
import dev.pk.order.producer.config.KafkaTopicsProperties;
import org.apache.avro.specific.SpecificRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Service responsible for publishing Avro order, payment, and reference records
 * as well as raw poison-pill strings to Kafka topics.
 */
@Service
public class OrderEventProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventProducer.class);

    private final KafkaTemplate<String, SpecificRecord> kafkaTemplate;
    private final KafkaTemplate<String, String> rawStringKafkaTemplate;
    private final KafkaTopicsProperties topics;

    /**
     * Creates a new producer service.
     *
     * @param kafkaTemplate Avro template used for {@link SpecificRecord} events
     * @param rawStringKafkaTemplate raw string template used for poison-pill records
     * @param topics configured destination Kafka topic names
     */
    public OrderEventProducer(
            @Qualifier("avroKafkaTemplate") KafkaTemplate<String, SpecificRecord> kafkaTemplate,
            @Qualifier("rawStringKafkaTemplate") KafkaTemplate<String, String> rawStringKafkaTemplate,
            KafkaTopicsProperties topics
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.rawStringKafkaTemplate = rawStringKafkaTemplate;
        this.topics = topics;
    }

    /**
     * Publishes an {@link Order} keyed by {@code orderId} to the orders topic.
     *
     * @param order order event to publish
     * @return future completing with the Kafka send metadata
     */
    public CompletableFuture<SendResult<String, SpecificRecord>> publishOrder(Order order) {
        log.info("Publishing Order {} for customer {} total={} {} status={}",
                order.getOrderId(), order.getCustomerId(), order.getTotalAmount(), order.getCurrency(), order.getStatus());
        return kafkaTemplate.send(topics.orders(), order.getOrderId(), order);
    }

    /**
     * Publishes a {@link PaymentEvent} keyed by {@code orderId} to the payments topic
     * so it co-partitions with its corresponding order.
     *
     * @param payment payment event to publish
     * @return future completing with the Kafka send metadata
     */
    public CompletableFuture<SendResult<String, SpecificRecord>> publishPayment(PaymentEvent payment) {
        log.info("Publishing Payment {} for order {} amount={} {} status={}",
                payment.getPaymentId(), payment.getOrderId(), payment.getAmount(), payment.getCurrency(), payment.getStatus());
        return kafkaTemplate.send(topics.payments(), payment.getOrderId(), payment);
    }

    /**
     * Publishes a {@link Customer} reference record keyed by {@code customerId} to the customers topic.
     *
     * @param customer customer record to publish
     * @return future completing with the Kafka send metadata
     */
    public CompletableFuture<SendResult<String, SpecificRecord>> publishCustomer(Customer customer) {
        log.info("Publishing Customer {} tier={} region={}",
                customer.getCustomerId(), customer.getTier(), customer.getRegion());
        return kafkaTemplate.send(topics.customers(), customer.getCustomerId(), customer);
    }

    /**
     * Publishes a {@link Product} reference record keyed by {@code productId} to the products topic.
     *
     * @param product product record to publish
     * @return future completing with the Kafka send metadata
     */
    public CompletableFuture<SendResult<String, SpecificRecord>> publishProduct(Product product) {
        log.info("Publishing Product {} sku={} category={} inStock={}",
                product.getProductId(), product.getSku(), product.getCategory(), product.getInStock());
        return kafkaTemplate.send(topics.products(), product.getProductId(), product);
    }

    /**
     * Publishes a raw string payload to the orders topic to simulate an invalid Avro record.
     *
     * @param key Kafka record key
     * @param rawPayload non-Avro string payload
     * @return future completing with the Kafka send metadata
     */
    public CompletableFuture<SendResult<String, String>> publishPoisonPill(String key, String rawPayload) {
        log.warn("Publishing poison-pill record to {} with key={}", topics.orders(), key);
        return rawStringKafkaTemplate.send(topics.orders(), key, rawPayload);
    }

    /**
     * Publishes all sample customers and products from {@link SampleCatalog}.
     *
     * @return counts of published customer and product records
     */
    public SeedResult seedReferenceData() {
        List<Customer> customers = SampleCatalog.customers();
        List<Product> products = SampleCatalog.products();
        customers.forEach(this::publishCustomer);
        products.forEach(this::publishProduct);
        return new SeedResult(customers.size(), products.size());
    }

    /**
     * Generates a random Order plus a payment outcome exercising INNER, LEFT, and OUTER join paths:
     * ~75% matching CAPTURED payment, ~15% DECLINED or mismatched amount, ~10% no payment event.
     *
     * @param orderTime event timestamp assigned to the generated order
     * @return the published {@link Order}
     */
    public Order publishRandomOrderAndPayment(Instant orderTime) {
        Order order = SampleCatalog.randomOrder(orderTime);
        publishOrder(order);

        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 75) {
            publishPayment(SampleCatalog.paymentForOrder(order, PaymentStatus.CAPTURED, order.getTotalAmount(), null));
        } else if (roll < 90) {
            BigDecimal mismatched = order.getTotalAmount()
                    .multiply(new BigDecimal("0.90"))
                    .setScale(2, RoundingMode.HALF_UP);
            publishPayment(SampleCatalog.paymentForOrder(order, PaymentStatus.DECLINED, mismatched, "INSUFFICIENT_FUNDS"));
        } else {
            log.debug("Skipping payment for order {} to exercise LEFT/OUTER join paths", order.getOrderId());
        }
        return order;
    }

    /**
     * Summary returned after seeding reference data.
     *
     * @param customersPublished number of customer records published
     * @param productsPublished number of product records published
     */
    public record SeedResult(int customersPublished, int productsPublished) {}
}
