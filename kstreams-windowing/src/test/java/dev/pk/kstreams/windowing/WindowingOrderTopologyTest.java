package dev.pk.kstreams.windowing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderStatus;
import dev.pk.order.avro.WindowedOrderSummary;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Produced;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link WindowingOrderTopology} using Kafka Streams
 * {@link TopologyTestDriver} and a mock Schema Registry.
 */
class WindowingOrderTopologyTest {

    private static final String INPUT_TOPIC = "orders";
    private static final String OUTPUT_TOPIC = "windowed-orders";
    private static final Instant BASE_TIME = Instant.parse("2026-01-01T10:00:00Z");

    private final String mockSchemaRegistryUrl = "mock://" + getClass().getSimpleName();
    private final WindowingOrderTopology topologyConfig = new WindowingOrderTopology(mockSchemaRegistryUrl);

    /**
     * Verifies that tumbling windows suppress output until grace expires and include
     * late events arriving within the grace period.
     */
    @Test
    void tumblingWindowSuppressesUntilGraceExpiresAndIncludesLateEventWithinGrace() {
        try (TopologyTestDriver driver = createDriver(topologyConfig::buildTumblingWindowStream, "tumbling-test")) {
            TestInputTopic<String, Order> input = createInputTopic(driver);
            TestOutputTopic<String, WindowedOrderSummary> output = createOutputTopic(driver);

            // Window [10:00:00Z, 10:01:00Z), grace 15s -> closes when stream time passes 10:01:15Z.
            input.pipeInput("ord-1", order("ord-1", "cust-1", OrderChannel.WEB, "100.00", BASE_TIME.plusSeconds(10)));
            assertTrue(output.isEmpty(), "Suppressed tumbling window must not emit before close");

            input.pipeInput("ord-2", order("ord-2", "cust-2", OrderChannel.WEB, "50.00", BASE_TIME.plusSeconds(40)));
            assertTrue(output.isEmpty(), "Suppressed tumbling window must remain buffered");

            // Advances stream time to 10:01:05Z (still inside 15s grace period for the first window).
            input.pipeInput("ord-3", order("ord-3", "cust-3", OrderChannel.WEB, "40.00", BASE_TIME.plusSeconds(65)));
            assertTrue(output.isEmpty(), "Window should stay open during the 15s grace period");

            // Late event belonging to [10:00:00Z, 10:01:00Z) arriving within grace must be included.
            input.pipeInput("ord-4", order("ord-4", "cust-4", OrderChannel.WEB, "25.00", BASE_TIME.plusSeconds(50)));
            assertTrue(output.isEmpty(), "Late event inside grace must not prematurely close the window");

            // Advances stream time to 10:01:16Z, closing [10:00:00Z, 10:01:00Z).
            input.pipeInput("ord-5", order("ord-5", "cust-5", OrderChannel.WEB, "10.00", BASE_TIME.plusSeconds(76)));

            List<KeyValue<String, WindowedOrderSummary>> records = output.readKeyValuesToList();
            assertEquals(1, records.size());

            KeyValue<String, WindowedOrderSummary> emitted = records.getFirst();
            assertEquals("WEB", emitted.key);

            WindowedOrderSummary summary = emitted.value;
            assertEquals("WEB", summary.getKey());
            assertEquals(WindowingOrderTopology.TUMBLING_TYPE, summary.getWindowType());
            assertTrue(summary.getIsFinal());
            assertEquals(BASE_TIME, summary.getWindowStart());
            assertEquals(BASE_TIME.plusSeconds(60), summary.getWindowEnd());
            assertEquals(3L, summary.getOrderCount());
            assertEquals(new BigDecimal("175.00"), summary.getTotalRevenue());
            assertEquals(new BigDecimal("58.33"), summary.getAverageOrderValue());
            assertEquals("USD", summary.getCurrency());
        }
    }

    /**
     * Verifies that hopping windows emit live updates across all overlapping 5-minute
     * windows advancing by 1 minute.
     */
    @Test
    void hoppingWindowEmitsLiveUpdatesAcrossOverlappingWindows() {
        try (TopologyTestDriver driver = createDriver(topologyConfig::buildHoppingWindowStream, "hopping-test")) {
            TestInputTopic<String, Order> input = createInputTopic(driver);
            TestOutputTopic<String, WindowedOrderSummary> output = createOutputTopic(driver);

            Instant orderTime = BASE_TIME.plusSeconds(310); // 10:05:10Z
            input.pipeInput("ord-1", order("ord-1", "cust-1", OrderChannel.MOBILE, "40.00", orderTime));

            List<KeyValue<String, WindowedOrderSummary>> firstBatch = output.readKeyValuesToList();
            assertEquals(5, firstBatch.size(), "5-minute window advancing by 1 minute overlaps 5 windows");

            Set<Instant> windowStarts = firstBatch.stream()
                    .map(kv -> kv.value.getWindowStart())
                    .collect(Collectors.toSet());
            assertEquals(
                    Set.of(
                            BASE_TIME.plusSeconds(60),
                            BASE_TIME.plusSeconds(120),
                            BASE_TIME.plusSeconds(180),
                            BASE_TIME.plusSeconds(240),
                            BASE_TIME.plusSeconds(300)),
                    windowStarts);

            for (KeyValue<String, WindowedOrderSummary> kv : firstBatch) {
                assertEquals("MOBILE", kv.key);
                assertEquals(WindowingOrderTopology.HOPPING_TYPE, kv.value.getWindowType());
                assertFalse(kv.value.getIsFinal());
                assertEquals(1L, kv.value.getOrderCount());
                assertEquals(new BigDecimal("40.00"), kv.value.getTotalRevenue());
                assertEquals(new BigDecimal("40.00"), kv.value.getAverageOrderValue());
            }

            // A second order 1 minute 10 seconds later overlaps 4 of the previous 5 windows.
            input.pipeInput("ord-2", order("ord-2", "cust-2", OrderChannel.MOBILE, "60.00", orderTime.plusSeconds(70)));
            List<KeyValue<String, WindowedOrderSummary>> secondBatch = output.readKeyValuesToList();
            assertEquals(5, secondBatch.size());

            long updatedOverlappingWindows = secondBatch.stream()
                    .filter(kv -> kv.value.getOrderCount() == 2L
                            && kv.value.getTotalRevenue().equals(new BigDecimal("100.00"))
                            && kv.value.getAverageOrderValue().equals(new BigDecimal("50.00"))
                            && !kv.value.getIsFinal())
                    .count();
            assertEquals(4L, updatedOverlappingWindows);
        }
    }

    /**
     * Verifies that sliding windows group same-customer orders within 30 seconds and keep
     * later orders in separate windows.
     */
    @Test
    void slidingWindowGroupsOrdersWithinThirtySecondsAndSeparatesLaterOrders() {
        try (TopologyTestDriver driver = createDriver(topologyConfig::buildSlidingWindowStream, "sliding-test")) {
            TestInputTopic<String, Order> input = createInputTopic(driver);
            TestOutputTopic<String, WindowedOrderSummary> output = createOutputTopic(driver);

            input.pipeInput("ord-1", order("ord-1", "cust-1", OrderChannel.API, "20.00", BASE_TIME));
            input.pipeInput("ord-2", order("ord-2", "cust-1", OrderChannel.API, "40.00", BASE_TIME.plusSeconds(20)));
            input.pipeInput("ord-3", order("ord-3", "cust-1", OrderChannel.API, "100.00", BASE_TIME.plusSeconds(120)));

            List<KeyValue<String, WindowedOrderSummary>> records = output.readKeyValuesToList();
            assertFalse(records.isEmpty());
            assertTrue(records.stream().allMatch(kv -> "cust-1".equals(kv.key)));
            assertTrue(records.stream().allMatch(kv -> WindowingOrderTopology.SLIDING_TYPE.equals(kv.value.getWindowType())));
            assertTrue(records.stream().allMatch(kv -> !kv.value.getIsFinal()));
            assertTrue(records.stream().noneMatch(kv -> kv.value.getOrderCount() == 3L));

            boolean foundGroupedPair = records.stream()
                    .map(kv -> kv.value)
                    .anyMatch(summary -> summary.getOrderCount() == 2L
                            && summary.getTotalRevenue().equals(new BigDecimal("60.00"))
                            && summary.getAverageOrderValue().equals(new BigDecimal("30.00")));
            assertTrue(foundGroupedPair, "Orders within 30s for the same customer must group into one sliding window");

            boolean foundSeparateThirdOrder = records.stream()
                    .map(kv -> kv.value)
                    .anyMatch(summary -> summary.getWindowEnd().equals(BASE_TIME.plusSeconds(120))
                            && summary.getOrderCount() == 1L
                            && summary.getTotalRevenue().equals(new BigDecimal("100.00"))
                            && summary.getAverageOrderValue().equals(new BigDecimal("100.00")));
            assertTrue(foundSeparateThirdOrder, "Order outside 30s must form a separate sliding window");
        }
    }

    /**
     * Verifies that session windows merge orders within the inactivity gap and emit once
     * the gap plus grace period elapses.
     */
    @Test
    void sessionWindowMergesActiveOrdersAndEmitsOnCloseAfterInactivityGapAndGrace() {
        try (TopologyTestDriver driver = createDriver(topologyConfig::buildSessionWindowStream, "session-test")) {
            TestInputTopic<String, Order> input = createInputTopic(driver);
            TestOutputTopic<String, WindowedOrderSummary> output = createOutputTopic(driver);

            // Two orders 30s apart merge into a single session [10:00:00Z, 10:00:30Z].
            input.pipeInput("ord-1", order("ord-1", "cust-9", OrderChannel.POS, "30.00", BASE_TIME));
            assertTrue(output.isEmpty(), "Suppressed session window must not emit before close");

            input.pipeInput("ord-2", order("ord-2", "cust-9", OrderChannel.POS, "70.00", BASE_TIME.plusSeconds(30)));
            assertTrue(output.isEmpty(), "Merged session window must remain buffered until close");

            // Order 5 minutes later exceeds 2m inactivity gap + 15s grace, closing the merged session.
            input.pipeInput("ord-3", order("ord-3", "cust-9", OrderChannel.POS, "50.00", BASE_TIME.plusSeconds(330)));

            List<KeyValue<String, WindowedOrderSummary>> records = output.readKeyValuesToList();
            assertEquals(1, records.size());

            KeyValue<String, WindowedOrderSummary> emitted = records.getFirst();
            assertEquals("cust-9", emitted.key);

            WindowedOrderSummary summary = emitted.value;
            assertEquals("cust-9", summary.getKey());
            assertEquals(WindowingOrderTopology.SESSION_TYPE, summary.getWindowType());
            assertTrue(summary.getIsFinal());
            assertEquals(BASE_TIME, summary.getWindowStart());
            assertEquals(BASE_TIME.plusSeconds(30), summary.getWindowEnd());
            assertEquals(2L, summary.getOrderCount());
            assertEquals(new BigDecimal("100.00"), summary.getTotalRevenue());
            assertEquals(new BigDecimal("50.00"), summary.getAverageOrderValue());
            assertEquals("USD", summary.getCurrency());
        }
    }

    private TopologyTestDriver createDriver(
            Function<KStream<String, Order>, KStream<String, WindowedOrderSummary>> streamBuilder, String appId) {
        StreamsBuilder builder = new StreamsBuilder();
        KStream<String, Order> inputStream =
                builder.stream(INPUT_TOPIC, Consumed.with(Serdes.String(), topologyConfig.orderSerde()));
        streamBuilder
                .apply(inputStream)
                .to(OUTPUT_TOPIC, Produced.with(Serdes.String(), topologyConfig.summarySerde()));

        Topology topology = builder.build();
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, appId);
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, SpecificAvroSerde.class);
        props.put(StreamsConfig.DEFAULT_TIMESTAMP_EXTRACTOR_CLASS_CONFIG, OrderEventTimestampExtractor.class.getName());
        props.put("schema.registry.url", mockSchemaRegistryUrl);
        return new TopologyTestDriver(topology, props);
    }

    private TestInputTopic<String, Order> createInputTopic(TopologyTestDriver driver) {
        return driver.createInputTopic(
                INPUT_TOPIC,
                Serdes.String().serializer(),
                topologyConfig.orderSerde().serializer(),
                Instant.EPOCH,
                java.time.Duration.ZERO);
    }

    private TestOutputTopic<String, WindowedOrderSummary> createOutputTopic(TopologyTestDriver driver) {
        return driver.createOutputTopic(
                OUTPUT_TOPIC,
                Serdes.String().deserializer(),
                topologyConfig.summarySerde().deserializer());
    }

    private static Order order(
            String orderId, String customerId, OrderChannel channel, String amount, Instant orderTime) {
        BigDecimal totalAmount = new BigDecimal(amount);
        OrderItem item = OrderItem.newBuilder()
                .setProductId("prod-1")
                .setSku("SKU-1")
                .setCategory("GENERAL")
                .setQuantity(1)
                .setUnitPrice(totalAmount)
                .build();
        return Order.newBuilder()
                .setOrderId(orderId)
                .setCustomerId(customerId)
                .setItems(List.of(item))
                .setStatus(OrderStatus.CREATED)
                .setChannel(channel)
                .setCurrency("USD")
                .setTotalAmount(totalAmount)
                .setShippingAddress(null)
                .setPromoCode(null)
                .setOrderTime(orderTime)
                .build();
    }
}
