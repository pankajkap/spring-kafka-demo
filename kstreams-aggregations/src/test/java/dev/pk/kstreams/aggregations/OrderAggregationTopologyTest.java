package dev.pk.kstreams.aggregations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.pk.order.avro.CustomerOrderStats;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderStatus;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link OrderAggregationTopology} using Kafka Streams {@link TopologyTestDriver}
 * and a mock Schema Registry scope.
 */
class OrderAggregationTopologyTest {

    private static final String ORDERS_TOPIC = "orders";
    private static final String CUSTOMER_ORDER_STATS_TOPIC = "customer-order-stats";
    private static final String ORDERS_BY_CHANNEL_TOPIC = "orders-by-channel-count";
    private static final String LATEST_CUSTOMER_ORDER_TOPIC = "latest-customer-order";

    private SpecificAvroSerde<Order> orderSerde;
    private SpecificAvroSerde<CustomerOrderStats> statsSerde;
    private TopologyTestDriver testDriver;
    private TestInputTopic<String, Order> ordersInput;
    private TestOutputTopic<String, CustomerOrderStats> statsOutput;
    private TestOutputTopic<String, Long> channelCountOutput;
    private TestOutputTopic<String, Order> latestOrderOutput;

    /**
     * Builds the three aggregation topologies with an isolated mock Schema Registry and opens
     * the {@link TopologyTestDriver} along with input and output topics.
     */
    @BeforeEach
    void setUp() {
        String mockSchemaRegistryUrl = "mock://" + getClass().getSimpleName();
        OrderAggregationTopology topologyConfig = new OrderAggregationTopology(mockSchemaRegistryUrl);

        orderSerde = OrderAggregationTopology.createAvroSerde(mockSchemaRegistryUrl);
        statsSerde = OrderAggregationTopology.createAvroSerde(mockSchemaRegistryUrl);

        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> orders =
                builder.stream(ORDERS_TOPIC, Consumed.with(Serdes.String(), orderSerde));

        topologyConfig.aggregateCustomerOrders()
                .apply(orders)
                .to(CUSTOMER_ORDER_STATS_TOPIC, Produced.with(Serdes.String(), statsSerde));

        topologyConfig.countOrdersByChannel()
                .apply(orders)
                .to(ORDERS_BY_CHANNEL_TOPIC, Produced.with(Serdes.String(), Serdes.Long()));

        topologyConfig.latestOrderByCustomer()
                .apply(orders)
                .to(LATEST_CUSTOMER_ORDER_TOPIC, Produced.with(Serdes.String(), orderSerde));

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "kstreams-aggregations-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, SpecificAvroSerde.class);
        props.put(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, mockSchemaRegistryUrl);

        testDriver = new TopologyTestDriver(builder.build(), props);
        ordersInput = testDriver.createInputTopic(
                ORDERS_TOPIC, Serdes.String().serializer(), orderSerde.serializer());
        statsOutput = testDriver.createOutputTopic(
                CUSTOMER_ORDER_STATS_TOPIC, Serdes.String().deserializer(), statsSerde.deserializer());
        channelCountOutput = testDriver.createOutputTopic(
                ORDERS_BY_CHANNEL_TOPIC, Serdes.String().deserializer(), Serdes.Long().deserializer());
        latestOrderOutput = testDriver.createOutputTopic(
                LATEST_CUSTOMER_ORDER_TOPIC, Serdes.String().deserializer(), orderSerde.deserializer());
    }

    /**
     * Closes the {@link TopologyTestDriver} and Avro serdes after each test.
     */
    @AfterEach
    void tearDown() {
        if (testDriver != null) {
            testDriver.close();
        }
        if (orderSerde != null) {
            orderSerde.close();
        }
        if (statsSerde != null) {
            statsSerde.close();
        }
    }

    /**
     * Verifies that customer aggregation accumulates valid orders and skips cancelled or
     * failed orders, updating both the output topic and state store.
     */
    @Test
    void aggregateCustomerOrdersAccumulatesValidOrdersAndSkipsCancelledOrFailed() {
        Instant t1 = Instant.parse("2026-01-10T10:00:00Z");
        Instant t2 = Instant.parse("2026-01-10T10:05:00Z");
        Instant t3 = Instant.parse("2026-01-10T10:10:00Z");
        Instant t4 = Instant.parse("2026-01-10T10:15:00Z");

        Order o1 = order("ord-1", "cust-1", OrderStatus.CREATED, OrderChannel.WEB,
                "150.00", t1, item("p1", 1, "100.00"), item("p2", 2, "25.00"));
        Order o2 = order("ord-2", "cust-1", OrderStatus.PAID, OrderChannel.MOBILE,
                "49.95", t2, item("p3", 2, "24.97"));
        Order cancelled = order("ord-3", "cust-1", OrderStatus.CANCELLED, OrderChannel.WEB,
                "999.00", t3, item("p4", 5, "199.80"));
        Order failed = order("ord-4", "cust-1", OrderStatus.FAILED, OrderChannel.API,
                "500.00", t4, item("p5", 3, "166.66"));
        Order o5 = order("ord-5", "cust-2", OrderStatus.SHIPPED, OrderChannel.WEB,
                "25.50", t2, item("p6", 1, "25.50"));

        ordersInput.pipeInput(o1.getOrderId(), o1);
        ordersInput.pipeInput(o2.getOrderId(), o2);
        ordersInput.pipeInput(cancelled.getOrderId(), cancelled);
        ordersInput.pipeInput(failed.getOrderId(), failed);
        ordersInput.pipeInput(o5.getOrderId(), o5);

        Map<String, CustomerOrderStats> emitted = statsOutput.readKeyValuesToMap();
        assertEquals(2, emitted.size());

        ReadOnlyKeyValueStore<String, CustomerOrderStats> store =
                testDriver.getKeyValueStore(OrderAggregationTopology.CUSTOMER_ORDER_STATS_STORE);

        CustomerOrderStats cust1 = store.get("cust-1");
        assertNotNull(cust1);
        assertEquals("cust-1", cust1.getCustomerId());
        assertEquals(2L, cust1.getOrderCount());
        assertEquals(5L, cust1.getTotalItems());
        assertEquals(new BigDecimal("199.95"), cust1.getTotalSpent());
        assertEquals("USD", cust1.getCurrency());
        assertEquals("ord-2", cust1.getLastOrderId());
        assertEquals(t2, cust1.getLastOrderTime());
        assertEquals(cust1, emitted.get("cust-1"));

        CustomerOrderStats cust2 = store.get("cust-2");
        assertNotNull(cust2);
        assertEquals(1L, cust2.getOrderCount());
        assertEquals(1L, cust2.getTotalItems());
        assertEquals(new BigDecimal("25.50"), cust2.getTotalSpent());
        assertEquals("ord-5", cust2.getLastOrderId());
        assertNull(store.get("cust-unknown"));
    }

    /**
     * Verifies that channel counting tallies orders per channel name in both the output topic
     * and state store.
     */
    @Test
    void countOrdersByChannelCountsAcrossWebAndMobile() {
        Instant base = Instant.parse("2026-01-10T12:00:00Z");

        ordersInput.pipeInput("ord-1", order("ord-1", "cust-1", OrderStatus.CREATED,
                OrderChannel.WEB, "10.00", base, item("p1", 1, "10.00")));
        ordersInput.pipeInput("ord-2", order("ord-2", "cust-2", OrderStatus.PAID,
                OrderChannel.MOBILE, "20.00", base.plusSeconds(10), item("p2", 1, "20.00")));
        ordersInput.pipeInput("ord-3", order("ord-3", "cust-3", OrderStatus.SHIPPED,
                OrderChannel.WEB, "30.00", base.plusSeconds(20), item("p3", 2, "15.00")));

        Map<String, Long> emittedCounts = channelCountOutput.readKeyValuesToMap();
        assertEquals(2L, emittedCounts.get("WEB"));
        assertEquals(1L, emittedCounts.get("MOBILE"));

        ReadOnlyKeyValueStore<String, Long> store =
                testDriver.getKeyValueStore(OrderAggregationTopology.ORDERS_BY_CHANNEL_COUNT_STORE);
        assertEquals(2L, store.get("WEB"));
        assertEquals(1L, store.get("MOBILE"));
        assertNull(store.get("POS"));
    }

    /**
     * Verifies that the latest-order reduction ignores out-of-order older events and advances
     * when a newer order arrives.
     */
    @Test
    void latestOrderByCustomerKeepsLatestOrderTimeWhenOlderEventArrivesSecond() {
        Instant tEarlier = Instant.parse("2026-01-10T09:00:00Z");
        Instant tLater = Instant.parse("2026-01-10T11:00:00Z");
        Instant tNewest = Instant.parse("2026-01-10T12:00:00Z");

        Order newer = order("ord-newer", "cust-1", OrderStatus.PAID,
                OrderChannel.WEB, "75.00", tLater, item("p1", 1, "75.00"));
        Order older = order("ord-older", "cust-1", OrderStatus.CREATED,
                OrderChannel.MOBILE, "40.00", tEarlier, item("p2", 1, "40.00"));
        Order newest = order("ord-newest", "cust-1", OrderStatus.SHIPPED,
                OrderChannel.API, "120.00", tNewest, item("p3", 3, "40.00"));

        ordersInput.pipeInput(newer.getOrderId(), newer);
        ordersInput.pipeInput(older.getOrderId(), older);

        ReadOnlyKeyValueStore<String, Order> store =
                testDriver.getKeyValueStore(OrderAggregationTopology.LATEST_CUSTOMER_ORDER_STORE);

        Order afterOutOfOrder = store.get("cust-1");
        assertNotNull(afterOutOfOrder);
        assertEquals("ord-newer", afterOutOfOrder.getOrderId());
        assertEquals(tLater, afterOutOfOrder.getOrderTime());

        Map<String, Order> emittedAfterOutOfOrder = latestOrderOutput.readKeyValuesToMap();
        assertEquals("ord-newer", emittedAfterOutOfOrder.get("cust-1").getOrderId());

        ordersInput.pipeInput(newest.getOrderId(), newest);
        Order afterNewest = store.get("cust-1");
        assertNotNull(afterNewest);
        assertEquals("ord-newest", afterNewest.getOrderId());
        assertEquals(tNewest, afterNewest.getOrderTime());
    }

    private static OrderItem item(String productId, int quantity, String unitPrice) {
        return OrderItem.newBuilder()
                .setProductId(productId)
                .setSku("SKU-" + productId)
                .setCategory("GENERAL")
                .setQuantity(quantity)
                .setUnitPrice(new BigDecimal(unitPrice))
                .build();
    }

    private static Order order(
            String orderId,
            String customerId,
            OrderStatus status,
            OrderChannel channel,
            String totalAmount,
            Instant orderTime,
            OrderItem... items) {
        return Order.newBuilder()
                .setOrderId(orderId)
                .setCustomerId(customerId)
                .setItems(List.of(items))
                .setStatus(status)
                .setChannel(channel)
                .setCurrency("USD")
                .setTotalAmount(new BigDecimal(totalAmount))
                .setShippingAddress(null)
                .setPromoCode(null)
                .setOrderTime(orderTime)
                .build();
    }
}
