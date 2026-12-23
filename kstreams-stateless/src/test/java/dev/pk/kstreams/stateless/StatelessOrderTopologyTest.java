package dev.pk.kstreams.stateless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderLineItemEvent;
import dev.pk.order.avro.OrderStatus;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Produced;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link StatelessOrderTopology} using Kafka Streams {@link TopologyTestDriver}
 * and a mock Schema Registry scope.
 */
class StatelessOrderTopologyTest {

    private static final String ORDERS_TOPIC = "orders";
    private static final String ORDERS_VALID_TOPIC = "orders-valid";
    private static final String ORDERS_HIGH_VALUE_TOPIC = "orders-high-value";
    private static final String ORDERS_STANDARD_TOPIC = "orders-standard";
    private static final String ORDERS_CANCELLED_OR_FAILED_TOPIC = "orders-cancelled-or-failed";
    private static final String ORDER_LINE_ITEMS_TOPIC = "order-line-items";

    private final StatelessOrderTopology topologyConfig = new StatelessOrderTopology();

    private String mockSchemaRegistryUrl() {
        return "mock://" + getClass().getSimpleName();
    }

    private <T extends SpecificRecord> SpecificAvroSerde<T> valueSerde(String schemaRegistryUrl) {
        SpecificAvroSerde<T> serde = new SpecificAvroSerde<>();
        serde.configure(
                Map.of(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl),
                false);
        return serde;
    }

    private Properties streamProperties(String applicationId, String schemaRegistryUrl) {
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, applicationId);
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, SpecificAvroSerde.class);
        props.put(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl);
        return props;
    }

    private OrderItem item(String productId, String sku, String category, int quantity, String unitPrice) {
        return OrderItem.newBuilder()
                .setProductId(productId)
                .setSku(sku)
                .setCategory(category)
                .setQuantity(quantity)
                .setUnitPrice(new BigDecimal(unitPrice))
                .build();
    }

    private Order order(
            String orderId,
            String customerId,
            List<OrderItem> items,
            OrderStatus status,
            OrderChannel channel,
            String currency,
            String totalAmount,
            String promoCode,
            Instant orderTime) {
        return Order.newBuilder()
                .setOrderId(orderId)
                .setCustomerId(customerId)
                .setItems(items)
                .setStatus(status)
                .setChannel(channel)
                .setCurrency(currency)
                .setTotalAmount(new BigDecimal(totalAmount))
                .setShippingAddress(null)
                .setPromoCode(promoCode)
                .setOrderTime(orderTime)
                .build();
    }

    /**
     * Verifies that invalid, empty, cancelled, and failed orders are dropped while surviving
     * orders have their currency and promo code normalized.
     */
    @Test
    void filterAndTransformOrdersDropsInvalidAndNormalizesFields() {
        String registryUrl = mockSchemaRegistryUrl();
        Instant now = Instant.parse("2026-01-15T10:15:30.123Z").truncatedTo(ChronoUnit.MILLIS);

        try (SpecificAvroSerde<Order> orderSerde = valueSerde(registryUrl)) {
            StreamsBuilder builder = new StreamsBuilder();
            KStream<String, Order> input = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), orderSerde));
            topologyConfig.filterAndTransformOrders().apply(input)
                    .to(ORDERS_VALID_TOPIC, Produced.with(Serdes.String(), orderSerde));

            try (TopologyTestDriver driver = new TopologyTestDriver(
                    builder.build(), streamProperties("test-filter-transform", registryUrl))) {

                TestInputTopic<String, Order> ordersIn = driver.createInputTopic(
                        ORDERS_TOPIC, new StringSerializer(), orderSerde.serializer());
                TestOutputTopic<String, Order> validOut = driver.createOutputTopic(
                        ORDERS_VALID_TOPIC, new StringDeserializer(), orderSerde.deserializer());

                OrderItem widget = item("prod-1", "SKU-1", "GADGETS", 1, "100.00");

                ordersIn.pipeInput("ord-1", order("ord-1", "cust-1", List.of(widget), OrderStatus.CREATED, OrderChannel.WEB, "usd", "100.00", "  save10  ", now));
                ordersIn.pipeInput("ord-2", order("ord-2", "cust-2", List.of(widget), OrderStatus.PAID, OrderChannel.MOBILE, "eur", "250.50", null, now));
                ordersIn.pipeInput("ord-zero", order("ord-zero", "cust-3", List.of(widget), OrderStatus.CREATED, OrderChannel.WEB, "USD", "0.00", null, now));
                ordersIn.pipeInput("ord-neg", order("ord-neg", "cust-4", List.of(widget), OrderStatus.CREATED, OrderChannel.WEB, "USD", "-15.00", null, now));
                ordersIn.pipeInput("ord-empty", order("ord-empty", "cust-5", List.of(), OrderStatus.CREATED, OrderChannel.WEB, "USD", "50.00", null, now));
                ordersIn.pipeInput("ord-cancelled", order("ord-cancelled", "cust-6", List.of(widget), OrderStatus.CANCELLED, OrderChannel.API, "USD", "150.00", "PROMO", now));
                ordersIn.pipeInput("ord-failed", order("ord-failed", "cust-7", List.of(widget), OrderStatus.FAILED, OrderChannel.POS, "USD", "150.00", "PROMO", now));

                List<KeyValue<String, Order>> results = validOut.readKeyValuesToList();
                assertEquals(2, results.size());

                assertEquals("ord-1", results.get(0).key);
                assertEquals("USD", results.get(0).value.getCurrency());
                assertEquals("SAVE10", results.get(0).value.getPromoCode());

                assertEquals("ord-2", results.get(1).key);
                assertEquals("EUR", results.get(1).value.getCurrency());
                assertNull(results.get(1).value.getPromoCode());
            }
        }
    }

    /**
     * Verifies that active orders split on the {@code 500} threshold and that cancelled or
     * failed orders route to the default branch.
     */
    @Test
    void branchOrdersRoutesHighValueStandardAndCancelledOrFailed() {
        String registryUrl = mockSchemaRegistryUrl();
        Instant now = Instant.parse("2026-01-15T10:15:30.123Z").truncatedTo(ChronoUnit.MILLIS);

        try (SpecificAvroSerde<Order> orderSerde = valueSerde(registryUrl)) {
            StreamsBuilder builder = new StreamsBuilder();
            KStream<String, Order> input = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), orderSerde));
            KStream<String, Order>[] branches = topologyConfig.branchOrders().apply(input);
            assertEquals(3, branches.length);

            branches[0].to(ORDERS_HIGH_VALUE_TOPIC, Produced.with(Serdes.String(), orderSerde));
            branches[1].to(ORDERS_STANDARD_TOPIC, Produced.with(Serdes.String(), orderSerde));
            branches[2].to(ORDERS_CANCELLED_OR_FAILED_TOPIC, Produced.with(Serdes.String(), orderSerde));

            try (TopologyTestDriver driver = new TopologyTestDriver(
                    builder.build(), streamProperties("test-branch", registryUrl))) {

                TestInputTopic<String, Order> ordersIn = driver.createInputTopic(
                        ORDERS_TOPIC, new StringSerializer(), orderSerde.serializer());
                TestOutputTopic<String, Order> highValueOut = driver.createOutputTopic(
                        ORDERS_HIGH_VALUE_TOPIC, new StringDeserializer(), orderSerde.deserializer());
                TestOutputTopic<String, Order> standardOut = driver.createOutputTopic(
                        ORDERS_STANDARD_TOPIC, new StringDeserializer(), orderSerde.deserializer());
                TestOutputTopic<String, Order> cancelledOrFailedOut = driver.createOutputTopic(
                        ORDERS_CANCELLED_OR_FAILED_TOPIC, new StringDeserializer(), orderSerde.deserializer());

                OrderItem sample = item("prod-1", "SKU-1", "BOOKS", 1, "50.00");

                ordersIn.pipeInput("hv-boundary", order("hv-boundary", "cust-1", List.of(sample), OrderStatus.CREATED, OrderChannel.WEB, "USD", "500.00", null, now));
                ordersIn.pipeInput("hv-paid", order("hv-paid", "cust-2", List.of(sample), OrderStatus.PAID, OrderChannel.API, "USD", "1250.00", null, now));
                ordersIn.pipeInput("std-border", order("std-border", "cust-3", List.of(sample), OrderStatus.VALIDATED, OrderChannel.MOBILE, "USD", "499.99", null, now));
                ordersIn.pipeInput("std-small", order("std-small", "cust-4", List.of(sample), OrderStatus.SHIPPED, OrderChannel.POS, "USD", "42.00", null, now));
                ordersIn.pipeInput("cancelled-hv", order("cancelled-hv", "cust-5", List.of(sample), OrderStatus.CANCELLED, OrderChannel.WEB, "USD", "999.99", null, now));
                ordersIn.pipeInput("failed-std", order("failed-std", "cust-6", List.of(sample), OrderStatus.FAILED, OrderChannel.WEB, "USD", "25.00", null, now));

                assertEquals(
                        List.of("hv-boundary", "hv-paid"),
                        highValueOut.readKeyValuesToList().stream().map(kv -> kv.key).toList());
                assertEquals(
                        List.of("std-border", "std-small"),
                        standardOut.readKeyValuesToList().stream().map(kv -> kv.key).toList());
                assertEquals(
                        List.of("cancelled-hv", "failed-std"),
                        cancelledOrFailedOut.readKeyValuesToList().stream().map(kv -> kv.key).toList());
            }
        }
    }

    /**
     * Verifies that multi-item orders emit one {@link OrderLineItemEvent} per item with the
     * expected line total while empty orders produce no output.
     */
    @Test
    void explodeLineItemsEmitsOneEventPerItemWithExactLineTotal() {
        String registryUrl = mockSchemaRegistryUrl();
        Instant now = Instant.parse("2026-01-15T10:15:30.123Z").truncatedTo(ChronoUnit.MILLIS);

        try (SpecificAvroSerde<Order> orderSerde = valueSerde(registryUrl);
                SpecificAvroSerde<OrderLineItemEvent> lineItemSerde = valueSerde(registryUrl)) {

            StreamsBuilder builder = new StreamsBuilder();
            KStream<String, Order> input = builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), orderSerde));
            topologyConfig.explodeLineItems().apply(input)
                    .to(ORDER_LINE_ITEMS_TOPIC, Produced.with(Serdes.String(), lineItemSerde));

            try (TopologyTestDriver driver = new TopologyTestDriver(
                    builder.build(), streamProperties("test-explode-line-items", registryUrl))) {

                TestInputTopic<String, Order> ordersIn = driver.createInputTopic(
                        ORDERS_TOPIC, new StringSerializer(), orderSerde.serializer());
                TestOutputTopic<String, OrderLineItemEvent> itemsOut = driver.createOutputTopic(
                        ORDER_LINE_ITEMS_TOPIC, new StringDeserializer(), lineItemSerde.deserializer());

                Order multiItemOrder = order(
                        "ord-multi",
                        "cust-42",
                        List.of(
                                item("prod-1", "SKU-1", "ELECTRONICS", 2, "19.99"),
                                item("prod-2", "SKU-2", "BOOKS", 3, "10.00"),
                                item("prod-3", "SKU-3", "HOME", 1, "125.50")),
                        OrderStatus.CREATED,
                        OrderChannel.MOBILE,
                        "USD",
                        "195.48",
                        "BUNDLE",
                        now);

                Order emptyOrder = order(
                        "ord-empty",
                        "cust-99",
                        List.of(),
                        OrderStatus.CREATED,
                        OrderChannel.WEB,
                        "USD",
                        "0.00",
                        null,
                        now);

                ordersIn.pipeInput("ord-multi", multiItemOrder);
                ordersIn.pipeInput("ord-empty", emptyOrder);

                List<KeyValue<String, OrderLineItemEvent>> results = itemsOut.readKeyValuesToList();
                assertEquals(3, results.size());

                OrderLineItemEvent first = results.get(0).value;
                assertEquals("ord-multi", results.get(0).key);
                assertEquals("ord-multi", first.getOrderId());
                assertEquals("cust-42", first.getCustomerId());
                assertEquals("prod-1", first.getProductId());
                assertEquals("SKU-1", first.getSku());
                assertEquals("ELECTRONICS", first.getCategory());
                assertEquals(2, first.getQuantity());
                assertEquals("USD", first.getCurrency());
                assertEquals(new BigDecimal("19.99"), first.getUnitPrice());
                assertEquals(new BigDecimal("39.98"), first.getLineTotal());
                assertEquals(OrderChannel.MOBILE, first.getChannel());
                assertEquals(now, first.getOrderTime());

                OrderLineItemEvent second = results.get(1).value;
                assertEquals("ord-multi", results.get(1).key);
                assertEquals("prod-2", second.getProductId());
                assertEquals(3, second.getQuantity());
                assertEquals(new BigDecimal("30.00"), second.getLineTotal());

                OrderLineItemEvent third = results.get(2).value;
                assertEquals("ord-multi", results.get(2).key);
                assertEquals("prod-3", third.getProductId());
                assertEquals(1, third.getQuantity());
                assertEquals(new BigDecimal("125.50"), third.getLineTotal());
            }
        }
    }
}
