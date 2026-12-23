package dev.pk.kstreams.joins;

import dev.pk.order.avro.Customer;
import dev.pk.order.avro.CustomerTier;
import dev.pk.order.avro.EnrichedOrder;
import dev.pk.order.avro.EnrichedOrderItem;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderLineItemEvent;
import dev.pk.order.avro.OrderPaymentJoinResult;
import dev.pk.order.avro.OrderStatus;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.PaymentMethod;
import dev.pk.order.avro.PaymentStatus;
import dev.pk.order.avro.Product;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.GlobalKTable;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Produced;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link OrderJoinsTopology} using Kafka Streams
 * {@link TopologyTestDriver} and a mock Schema Registry.
 */
class OrderJoinsTopologyTest {

    private static final String SCHEMA_REGISTRY_URL = "mock://" + OrderJoinsTopologyTest.class.getSimpleName();
    private static final Instant BASE_TIME = Instant.parse("2026-01-15T10:00:00Z");

    private static final String ORDERS_TOPIC = "orders";
    private static final String PAYMENTS_TOPIC = "payments";
    private static final String CUSTOMERS_TOPIC = "customers";
    private static final String ORDER_LINE_ITEMS_TOPIC = "order-line-items";
    private static final String PRODUCTS_TOPIC = "products";

    private static final String INNER_OUTPUT_TOPIC = "order-payment-join-inner";
    private static final String LEFT_OUTPUT_TOPIC = "order-payment-join-left";
    private static final String OUTER_OUTPUT_TOPIC = "order-payment-join-outer";
    private static final String ENRICHED_ORDERS_TOPIC = "enriched-orders";
    private static final String ENRICHED_ORDER_ITEMS_TOPIC = "enriched-order-items";

    private final OrderJoinsTopology topologyFactory = new OrderJoinsTopology(SCHEMA_REGISTRY_URL);
    private TopologyTestDriver testDriver;

    /**
     * Closes the {@link TopologyTestDriver} created by the current test, if any.
     */
    @AfterEach
    void tearDown() {
        if (testDriver != null) {
            testDriver.close();
            testDriver = null;
        }
    }

    /**
     * Verifies that the inner join matches order and payment pairs within the window,
     * checks amount equality, and excludes out-of-window pairs.
     */
    @Test
    void innerJoinMatchesOrderAndPaymentWithinWindowAndChecksAmount() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), serde()));
        KStream<String, PaymentEvent> payments = builder.stream(PAYMENTS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.innerJoinOrderPayment()
                .apply(orders, payments)
                .to(INNER_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("inner-join-test"));

        TestInputTopic<String, Order> orderInput = inputTopic(ORDERS_TOPIC);
        TestInputTopic<String, PaymentEvent> paymentInput = inputTopic(PAYMENTS_TOPIC);
        TestOutputTopic<String, OrderPaymentJoinResult> output = outputTopic(INNER_OUTPUT_TOPIC);

        // Matching amount within window
        orderInput.pipeInput("order-1", sampleOrder("order-1", "cust-1", new BigDecimal("99.95"), BASE_TIME), BASE_TIME);
        paymentInput.pipeInput(
                "order-1",
                samplePayment("pay-1", "order-1", new BigDecimal("99.95"), PaymentStatus.CAPTURED, null, BASE_TIME.plusSeconds(30)),
                BASE_TIME.plusSeconds(30)
        );

        // Mismatched amount within window
        Instant t2 = BASE_TIME.plusSeconds(60);
        orderInput.pipeInput("order-2", sampleOrder("order-2", "cust-2", new BigDecimal("150.00"), t2), t2);
        paymentInput.pipeInput(
                "order-2",
                samplePayment("pay-2", "order-2", new BigDecimal("140.00"), PaymentStatus.DECLINED, "PARTIAL_AMOUNT", t2.plusSeconds(15)),
                t2.plusSeconds(15)
        );

        // Outside 5-minute window — must not join
        Instant t3 = BASE_TIME.plus(Duration.ofMinutes(10));
        orderInput.pipeInput("order-3", sampleOrder("order-3", "cust-3", new BigDecimal("50.00"), t3), t3);
        paymentInput.pipeInput(
                "order-3",
                samplePayment("pay-3", "order-3", new BigDecimal("50.00"), PaymentStatus.CAPTURED, null, t3.plus(Duration.ofMinutes(6))),
                t3.plus(Duration.ofMinutes(6))
        );

        List<KeyValue<String, OrderPaymentJoinResult>> results = output.readKeyValuesToList();
        assertEquals(2, results.size());

        OrderPaymentJoinResult matched = results.get(0).value;
        assertEquals("order-1", results.get(0).key);
        assertEquals("order-1", matched.getOrderId());
        assertEquals(OrderJoinsTopology.JOIN_TYPE_INNER, matched.getJoinType());
        assertEquals(OrderStatus.CREATED, matched.getOrderStatus());
        assertEquals(new BigDecimal("99.95"), matched.getOrderAmount());
        assertEquals("pay-1", matched.getPaymentId());
        assertEquals(PaymentStatus.CAPTURED, matched.getPaymentStatus());
        assertEquals(new BigDecimal("99.95"), matched.getPaymentAmount());
        assertEquals(PaymentMethod.CARD, matched.getPaymentMethod());
        assertNull(matched.getFailureReason());
        assertEquals("USD", matched.getCurrency());
        assertTrue(matched.getAmountMatched());
        assertEquals(BASE_TIME.plusSeconds(30), matched.getEvaluatedAt());

        OrderPaymentJoinResult mismatched = results.get(1).value;
        assertEquals("order-2", results.get(1).key);
        assertEquals(OrderJoinsTopology.JOIN_TYPE_INNER, mismatched.getJoinType());
        assertEquals("PARTIAL_AMOUNT", mismatched.getFailureReason());
        assertFalse(mismatched.getAmountMatched());
    }

    /**
     * Verifies that the left join emits an unmatched order with {@code null} payment
     * fields once stream time passes the join window and grace period.
     */
    @Test
    void leftJoinEmitsOrderWithNullPaymentFieldsWhenNoPaymentArrives() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), serde()));
        KStream<String, PaymentEvent> payments = builder.stream(PAYMENTS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.leftJoinOrderPayment()
                .apply(orders, payments)
                .to(LEFT_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("left-join-test"));

        TestInputTopic<String, Order> orderInput = inputTopic(ORDERS_TOPIC);
        TestInputTopic<String, PaymentEvent> paymentInput = inputTopic(PAYMENTS_TOPIC);
        TestOutputTopic<String, OrderPaymentJoinResult> output = outputTopic(LEFT_OUTPUT_TOPIC);

        orderInput.pipeInput("order-unpaid", sampleOrder("order-unpaid", "cust-1", new BigDecimal("120.00"), BASE_TIME), BASE_TIME);

        // Advance stream time past window (5m) + grace (10s) on both inputs using non-matching keys
        Instant advanceTime = BASE_TIME.plus(Duration.ofMinutes(6));
        orderInput.pipeInput("watermark-order", sampleOrder("watermark-order", "cust-w", new BigDecimal("1.00"), advanceTime), advanceTime);
        paymentInput.pipeInput(
                "watermark-payment",
                samplePayment("pay-w", "watermark-payment", new BigDecimal("1.00"), PaymentStatus.INITIATED, null, advanceTime),
                advanceTime
        );

        List<KeyValue<String, OrderPaymentJoinResult>> results = output.readKeyValuesToList();
        OrderPaymentJoinResult leftOnly = results.stream()
                .filter(kv -> "order-unpaid".equals(kv.key))
                .map(kv -> kv.value)
                .findFirst()
                .orElse(null);

        assertNotNull(leftOnly, "Expected unmatched LEFT join result for order-unpaid");
        assertEquals("order-unpaid", leftOnly.getOrderId());
        assertEquals(OrderJoinsTopology.JOIN_TYPE_LEFT, leftOnly.getJoinType());
        assertEquals(OrderStatus.CREATED, leftOnly.getOrderStatus());
        assertEquals(new BigDecimal("120.00"), leftOnly.getOrderAmount());
        assertNull(leftOnly.getPaymentId());
        assertNull(leftOnly.getPaymentStatus());
        assertNull(leftOnly.getPaymentAmount());
        assertNull(leftOnly.getPaymentMethod());
        assertNull(leftOnly.getFailureReason());
        assertEquals("USD", leftOnly.getCurrency());
        assertFalse(leftOnly.getAmountMatched());
        assertEquals(BASE_TIME, leftOnly.getEvaluatedAt());
    }

    /**
     * Verifies that the outer join emits an orphan payment with {@code null} order fields
     * once stream time passes the join window and grace period.
     */
    @Test
    void outerJoinEmitsOrphanPaymentWithNullOrderFieldsWhenNoOrderArrives() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), serde()));
        KStream<String, PaymentEvent> payments = builder.stream(PAYMENTS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.outerJoinOrderPayment()
                .apply(orders, payments)
                .to(OUTER_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("outer-join-test"));

        TestInputTopic<String, Order> orderInput = inputTopic(ORDERS_TOPIC);
        TestInputTopic<String, PaymentEvent> paymentInput = inputTopic(PAYMENTS_TOPIC);
        TestOutputTopic<String, OrderPaymentJoinResult> output = outputTopic(OUTER_OUTPUT_TOPIC);

        paymentInput.pipeInput(
                "order-orphan",
                samplePayment("pay-orphan", "order-orphan", new BigDecimal("55.00"), PaymentStatus.DECLINED, "INSUFFICIENT_FUNDS", BASE_TIME),
                BASE_TIME
        );

        // Advance stream time past window (5m) + grace (10s) on both inputs using non-matching keys
        Instant advanceTime = BASE_TIME.plus(Duration.ofMinutes(6));
        orderInput.pipeInput("watermark-order", sampleOrder("watermark-order", "cust-w", new BigDecimal("1.00"), advanceTime), advanceTime);
        paymentInput.pipeInput(
                "watermark-payment",
                samplePayment("pay-w", "watermark-payment", new BigDecimal("1.00"), PaymentStatus.INITIATED, null, advanceTime),
                advanceTime
        );

        List<KeyValue<String, OrderPaymentJoinResult>> results = output.readKeyValuesToList();
        OrderPaymentJoinResult rightOnly = results.stream()
                .filter(kv -> "order-orphan".equals(kv.key))
                .map(kv -> kv.value)
                .findFirst()
                .orElse(null);

        assertNotNull(rightOnly, "Expected orphan OUTER join result for order-orphan");
        assertEquals("order-orphan", rightOnly.getOrderId());
        assertEquals(OrderJoinsTopology.JOIN_TYPE_OUTER, rightOnly.getJoinType());
        assertNull(rightOnly.getOrderStatus());
        assertNull(rightOnly.getOrderAmount());
        assertEquals("pay-orphan", rightOnly.getPaymentId());
        assertEquals(PaymentStatus.DECLINED, rightOnly.getPaymentStatus());
        assertEquals(new BigDecimal("55.00"), rightOnly.getPaymentAmount());
        assertEquals(PaymentMethod.CARD, rightOnly.getPaymentMethod());
        assertEquals("INSUFFICIENT_FUNDS", rightOnly.getFailureReason());
        assertEquals("USD", rightOnly.getCurrency());
        assertFalse(rightOnly.getAmountMatched());
        assertEquals(BASE_TIME, rightOnly.getEvaluatedAt());
    }

    /**
     * Verifies that inner, left, and outer order-payment joins can coexist in the same
     * topology without state store name collisions.
     */
    @Test
    void allThreeOrderPaymentJoinsCoexistWithoutStoreNameCollisions() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), serde()));
        KStream<String, PaymentEvent> payments = builder.stream(PAYMENTS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.innerJoinOrderPayment()
                .apply(orders, payments)
                .to(INNER_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));
        topologyFactory.leftJoinOrderPayment()
                .apply(orders, payments)
                .to(LEFT_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));
        topologyFactory.outerJoinOrderPayment()
                .apply(orders, payments)
                .to(OUTER_OUTPUT_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("coexisting-joins-test"));

        TestInputTopic<String, Order> orderInput = inputTopic(ORDERS_TOPIC);
        TestInputTopic<String, PaymentEvent> paymentInput = inputTopic(PAYMENTS_TOPIC);

        orderInput.pipeInput("order-10", sampleOrder("order-10", "cust-10", new BigDecimal("42.00"), BASE_TIME), BASE_TIME);
        paymentInput.pipeInput(
                "order-10",
                samplePayment("pay-10", "order-10", new BigDecimal("42.00"), PaymentStatus.CAPTURED, null, BASE_TIME.plusSeconds(5)),
                BASE_TIME.plusSeconds(5)
        );

        assertEquals(OrderJoinsTopology.JOIN_TYPE_INNER,
                this.<OrderPaymentJoinResult>outputTopic(INNER_OUTPUT_TOPIC).readValue().getJoinType());
        assertEquals(OrderJoinsTopology.JOIN_TYPE_LEFT,
                this.<OrderPaymentJoinResult>outputTopic(LEFT_OUTPUT_TOPIC).readValue().getJoinType());
        assertEquals(OrderJoinsTopology.JOIN_TYPE_OUTER,
                this.<OrderPaymentJoinResult>outputTopic(OUTER_OUTPUT_TOPIC).readValue().getJoinType());
    }

    /**
     * Verifies that the {@code KStream}-{@code KTable} join enriches orders when a
     * customer record exists and emits {@code null} customer fields otherwise.
     */
    @Test
    void joinOrderWithCustomerEnrichesWhenPresentAndHandlesMissingCustomer() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), serde()));
        KTable<String, Customer> customers = builder.table(CUSTOMERS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.joinOrderWithCustomer()
                .apply(orders, customers)
                .to(ENRICHED_ORDERS_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("kstream-ktable-test"));

        TestInputTopic<String, Customer> customerInput = inputTopic(CUSTOMERS_TOPIC);
        TestInputTopic<String, Order> orderInput = inputTopic(ORDERS_TOPIC);
        TestOutputTopic<String, EnrichedOrder> output = outputTopic(ENRICHED_ORDERS_TOPIC);

        Customer customer = Customer.newBuilder()
                .setCustomerId("cust-1")
                .setFullName("Ada Lovelace")
                .setEmail("ada@example.com")
                .setTier(CustomerTier.PLATINUM)
                .setRegion("EU")
                .setActive(true)
                .setUpdatedAt(BASE_TIME.minusSeconds(60))
                .build();
        customerInput.pipeInput("cust-1", customer, BASE_TIME.minusSeconds(60));

        orderInput.pipeInput("order-1", sampleOrder("order-1", "cust-1", new BigDecimal("99.95"), BASE_TIME), BASE_TIME);
        orderInput.pipeInput("order-2", sampleOrder("order-2", "cust-missing", new BigDecimal("25.00"), BASE_TIME), BASE_TIME);

        List<KeyValue<String, EnrichedOrder>> results = output.readKeyValuesToList();
        assertEquals(2, results.size());

        KeyValue<String, EnrichedOrder> enrichedKv = results.get(0);
        assertEquals("cust-1", enrichedKv.key);
        EnrichedOrder enriched = enrichedKv.value;
        assertEquals("order-1", enriched.getOrderId());
        assertEquals("cust-1", enriched.getCustomerId());
        assertEquals("Ada Lovelace", enriched.getCustomerName());
        assertEquals(CustomerTier.PLATINUM, enriched.getCustomerTier());
        assertEquals("EU", enriched.getCustomerRegion());
        assertEquals(1, enriched.getItemCount());
        assertEquals(new BigDecimal("99.95"), enriched.getTotalAmount());
        assertEquals("USD", enriched.getCurrency());
        assertEquals(OrderStatus.CREATED, enriched.getStatus());
        assertEquals(OrderChannel.WEB, enriched.getChannel());
        assertEquals(BASE_TIME, enriched.getOrderTime());

        KeyValue<String, EnrichedOrder> missingKv = results.get(1);
        assertEquals("cust-missing", missingKv.key);
        EnrichedOrder missing = missingKv.value;
        assertEquals("order-2", missing.getOrderId());
        assertEquals("cust-missing", missing.getCustomerId());
        assertNull(missing.getCustomerName());
        assertNull(missing.getCustomerTier());
        assertNull(missing.getCustomerRegion());
        assertEquals(new BigDecimal("25.00"), missing.getTotalAmount());
    }

    /**
     * Verifies that the {@code KStream}-{@code GlobalKTable} join enriches line items
     * without co-partitioning by key and emits {@code null} product fields when missing.
     */
    @Test
    void joinOrderItemWithProductEnrichesWithoutCoPartitioningAndHandlesMissingProduct() {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, OrderLineItemEvent> items = builder.stream(ORDER_LINE_ITEMS_TOPIC, Consumed.with(Serdes.String(), serde()));
        GlobalKTable<String, Product> products = builder.globalTable(PRODUCTS_TOPIC, Consumed.with(Serdes.String(), serde()));

        topologyFactory.joinOrderItemWithProduct()
                .apply(items, products)
                .to(ENRICHED_ORDER_ITEMS_TOPIC, Produced.with(Serdes.String(), serde()));

        testDriver = new TopologyTestDriver(builder.build(), streamProperties("kstream-globalktable-test"));

        TestInputTopic<String, Product> productInput = inputTopic(PRODUCTS_TOPIC);
        TestInputTopic<String, OrderLineItemEvent> itemInput = inputTopic(ORDER_LINE_ITEMS_TOPIC);
        TestOutputTopic<String, EnrichedOrderItem> output = outputTopic(ENRICHED_ORDER_ITEMS_TOPIC);

        Product product = Product.newBuilder()
                .setProductId("prod-1")
                .setSku("SKU-KB-01")
                .setName("Mechanical Keyboard")
                .setCategory("Peripherals")
                .setCurrency("USD")
                .setUnitPrice(new BigDecimal("149.99"))
                .setInStock(true)
                .setUpdatedAt(BASE_TIME.minusSeconds(120))
                .build();
        productInput.pipeInput("prod-1", product, BASE_TIME.minusSeconds(120));

        // Keyed by orderId (different from GlobalKTable key productId)
        itemInput.pipeInput("order-1", sampleLineItem("order-1", "prod-1", "SKU-KB-01", 2, new BigDecimal("149.99")), BASE_TIME);
        itemInput.pipeInput("order-2", sampleLineItem("order-2", "prod-missing", "SKU-XX-99", 1, new BigDecimal("19.99")), BASE_TIME);

        List<KeyValue<String, EnrichedOrderItem>> results = output.readKeyValuesToList();
        assertEquals(2, results.size());

        KeyValue<String, EnrichedOrderItem> enrichedKv = results.get(0);
        assertEquals("order-1", enrichedKv.key);
        EnrichedOrderItem enriched = enrichedKv.value;
        assertEquals("order-1", enriched.getOrderId());
        assertEquals("prod-1", enriched.getProductId());
        assertEquals("Mechanical Keyboard", enriched.getProductName());
        assertEquals("SKU-KB-01", enriched.getSku());
        assertEquals("Peripherals", enriched.getCategory());
        assertEquals(2, enriched.getQuantity());
        assertEquals("USD", enriched.getCurrency());
        assertEquals(new BigDecimal("299.98"), enriched.getLineTotal());
        assertEquals(Boolean.TRUE, enriched.getInStock());
        assertEquals(BASE_TIME, enriched.getOrderTime());

        KeyValue<String, EnrichedOrderItem> missingKv = results.get(1);
        assertEquals("order-2", missingKv.key);
        EnrichedOrderItem missing = missingKv.value;
        assertEquals("order-2", missing.getOrderId());
        assertEquals("prod-missing", missing.getProductId());
        assertNull(missing.getProductName());
        assertNull(missing.getInStock());
        assertEquals(new BigDecimal("19.99"), missing.getLineTotal());
    }

    private <T extends SpecificRecord> SpecificAvroSerde<T> serde() {
        SpecificAvroSerde<T> serde = new SpecificAvroSerde<>();
        serde.configure(Map.of(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, SCHEMA_REGISTRY_URL), false);
        return serde;
    }

    private <T extends SpecificRecord> TestInputTopic<String, T> inputTopic(String topic) {
        return testDriver.createInputTopic(topic, Serdes.String().serializer(), this.<T>serde().serializer());
    }

    private <T extends SpecificRecord> TestOutputTopic<String, T> outputTopic(String topic) {
        return testDriver.createOutputTopic(topic, Serdes.String().deserializer(), this.<T>serde().deserializer());
    }

    private static Properties streamProperties(String appId) {
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, appId);
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, SpecificAvroSerde.class);
        props.put(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, SCHEMA_REGISTRY_URL);
        return props;
    }

    private static Order sampleOrder(String orderId, String customerId, BigDecimal totalAmount, Instant orderTime) {
        OrderItem item = OrderItem.newBuilder()
                .setProductId("prod-1")
                .setSku("SKU-KB-01")
                .setCategory("Peripherals")
                .setQuantity(1)
                .setUnitPrice(totalAmount)
                .build();

        return Order.newBuilder()
                .setOrderId(orderId)
                .setCustomerId(customerId)
                .setItems(List.of(item))
                .setStatus(OrderStatus.CREATED)
                .setChannel(OrderChannel.WEB)
                .setCurrency("USD")
                .setTotalAmount(totalAmount)
                .setOrderTime(orderTime)
                .build();
    }

    private static PaymentEvent samplePayment(
            String paymentId,
            String orderId,
            BigDecimal amount,
            PaymentStatus status,
            String failureReason,
            Instant eventTime) {
        return PaymentEvent.newBuilder()
                .setPaymentId(paymentId)
                .setOrderId(orderId)
                .setAmount(amount)
                .setCurrency("USD")
                .setMethod(PaymentMethod.CARD)
                .setStatus(status)
                .setFailureReason(failureReason)
                .setEventTime(eventTime)
                .build();
    }

    private static OrderLineItemEvent sampleLineItem(
            String orderId,
            String productId,
            String sku,
            int quantity,
            BigDecimal unitPrice) {
        return OrderLineItemEvent.newBuilder()
                .setOrderId(orderId)
                .setCustomerId("cust-1")
                .setProductId(productId)
                .setSku(sku)
                .setCategory("Peripherals")
                .setQuantity(quantity)
                .setCurrency("USD")
                .setUnitPrice(unitPrice)
                .setLineTotal(unitPrice.multiply(BigDecimal.valueOf(quantity)))
                .setChannel(OrderChannel.WEB)
                .setOrderTime(BASE_TIME)
                .build();
    }
}
