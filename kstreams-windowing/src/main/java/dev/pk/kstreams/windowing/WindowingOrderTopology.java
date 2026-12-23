package dev.pk.kstreams.windowing;

import dev.pk.order.avro.Order;
import dev.pk.order.avro.WindowedOrderSummary;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.SessionWindows;
import org.apache.kafka.streams.kstream.SlidingWindows;
import org.apache.kafka.streams.kstream.Suppressed;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.kstream.Windowed;
import org.apache.kafka.streams.state.SessionStore;
import org.apache.kafka.streams.state.WindowStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Cloud Stream Kafka Streams topology configuration demonstrating tumbling,
 * hopping, sliding, and session window aggregations over {@link Order} events.
 */
@Configuration
public class WindowingOrderTopology {

    /** State store name for tumbling window aggregations. */
    public static final String TUMBLING_STORE = "tumbling-orders-store";
    /** State store name for hopping window aggregations. */
    public static final String HOPPING_STORE = "hopping-orders-store";
    /** State store name for sliding window aggregations. */
    public static final String SLIDING_STORE = "sliding-orders-store";
    /** State store name for session window aggregations. */
    public static final String SESSION_STORE = "session-orders-store";

    /** Window type label for tumbling windows. */
    public static final String TUMBLING_TYPE = "TUMBLING";
    /** Window type label for hopping windows. */
    public static final String HOPPING_TYPE = "HOPPING";
    /** Window type label for sliding windows. */
    public static final String SLIDING_TYPE = "SLIDING";
    /** Window type label for session windows. */
    public static final String SESSION_TYPE = "SESSION";

    /** Fallback currency code used when an order or summary has a null or blank currency. */
    public static final String DEFAULT_CURRENCY = "USD";
    private static final BigDecimal ZERO_AMOUNT = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final String schemaRegistryUrl;

    /**
     * Creates the topology configuration using the given Confluent Schema Registry URL.
     *
     * @param schemaRegistryUrl Schema Registry base URL used to configure Avro value serdes
     */
    public WindowingOrderTopology(
            @Value("${spring.cloud.stream.kafka.streams.binder.configuration.schema.registry.url:${SCHEMA_REGISTRY_URL:http://localhost:8082}}")
            String schemaRegistryUrl) {
        this.schemaRegistryUrl = schemaRegistryUrl;
    }

    /**
     * Spring Cloud Stream processor binding for tumbling window order summaries.
     *
     * @return function building the tumbling window stream
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, WindowedOrderSummary>> tumblingWindowOrders() {
        return this::buildTumblingWindowStream;
    }

    /**
     * Spring Cloud Stream processor binding for hopping window order summaries.
     *
     * @return function building the hopping window stream
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, WindowedOrderSummary>> hoppingWindowOrders() {
        return this::buildHoppingWindowStream;
    }

    /**
     * Spring Cloud Stream processor binding for sliding window order summaries.
     *
     * @return function building the sliding window stream
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, WindowedOrderSummary>> slidingWindowOrders() {
        return this::buildSlidingWindowStream;
    }

    /**
     * Spring Cloud Stream processor binding for session window order summaries.
     *
     * @return function building the session window stream
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, WindowedOrderSummary>> sessionWindowOrders() {
        return this::buildSessionWindowStream;
    }

    /**
     * Aggregates orders by channel into 1-minute tumbling windows with a 15-second grace
     * period and suppresses emission until each window closes ({@code isFinal = true}).
     *
     * @param orders input stream of order events
     * @return stream of finalized tumbling window summaries keyed by order channel name
     */
    public KStream<String, WindowedOrderSummary> buildTumblingWindowStream(KStream<String, Order> orders) {
        return orders
                .filter((key, order) -> order != null && order.getChannel() != null)
                .groupBy(
                        (key, order) -> order.getChannel().name(),
                        Grouped.with(Serdes.String(), orderSerde()))
                .windowedBy(TimeWindows.ofSizeAndGrace(Duration.ofMinutes(1), Duration.ofSeconds(15)))
                .aggregate(
                        () -> initialSummary(TUMBLING_TYPE, true),
                        WindowingOrderTopology::accumulateOrder,
                        windowMaterialized(TUMBLING_STORE))
                .suppress(Suppressed.untilWindowCloses(Suppressed.BufferConfig.unbounded())
                        .withName("tumbling-orders-suppress"))
                .toStream()
                .filter((windowedKey, summary) -> summary != null)
                .map((windowedKey, summary) -> toOutputPair(windowedKey, summary, TUMBLING_TYPE, true));
    }

    /**
     * Aggregates orders by channel into 5-minute hopping windows advancing every 1 minute
     * with a 30-second grace period, emitting live updates ({@code isFinal = false}).
     *
     * @param orders input stream of order events
     * @return stream of live hopping window summaries keyed by order channel name
     */
    public KStream<String, WindowedOrderSummary> buildHoppingWindowStream(KStream<String, Order> orders) {
        return orders
                .filter((key, order) -> order != null && order.getChannel() != null)
                .groupBy(
                        (key, order) -> order.getChannel().name(),
                        Grouped.with(Serdes.String(), orderSerde()))
                .windowedBy(TimeWindows.ofSizeAndGrace(Duration.ofMinutes(5), Duration.ofSeconds(30))
                        .advanceBy(Duration.ofMinutes(1)))
                .aggregate(
                        () -> initialSummary(HOPPING_TYPE, false),
                        WindowingOrderTopology::accumulateOrder,
                        windowMaterialized(HOPPING_STORE))
                .toStream()
                .filter((windowedKey, summary) -> summary != null)
                .map((windowedKey, summary) -> toOutputPair(windowedKey, summary, HOPPING_TYPE, false));
    }

    /**
     * Aggregates orders by customer ID into 30-second sliding windows with a 10-second
     * grace period, emitting live updates ({@code isFinal = false}).
     *
     * @param orders input stream of order events
     * @return stream of live sliding window summaries keyed by customer ID
     */
    public KStream<String, WindowedOrderSummary> buildSlidingWindowStream(KStream<String, Order> orders) {
        return orders
                .filter((key, order) -> order != null && order.getCustomerId() != null)
                .groupBy(
                        (key, order) -> order.getCustomerId(),
                        Grouped.with(Serdes.String(), orderSerde()))
                .windowedBy(SlidingWindows.ofTimeDifferenceAndGrace(Duration.ofSeconds(30), Duration.ofSeconds(10)))
                .aggregate(
                        () -> initialSummary(SLIDING_TYPE, false),
                        WindowingOrderTopology::accumulateOrder,
                        windowMaterialized(SLIDING_STORE))
                .toStream()
                .filter((windowedKey, summary) -> summary != null)
                .map((windowedKey, summary) -> toOutputPair(windowedKey, summary, SLIDING_TYPE, false));
    }

    /**
     * Aggregates orders by customer ID into session windows with a 2-minute inactivity gap
     * and 15-second grace period, suppressing emission until each session closes
     * ({@code isFinal = true}).
     *
     * @param orders input stream of order events
     * @return stream of finalized session window summaries keyed by customer ID
     */
    public KStream<String, WindowedOrderSummary> buildSessionWindowStream(KStream<String, Order> orders) {
        return orders
                .filter((key, order) -> order != null && order.getCustomerId() != null)
                .groupBy(
                        (key, order) -> order.getCustomerId(),
                        Grouped.with(Serdes.String(), orderSerde()))
                .windowedBy(SessionWindows.ofInactivityGapAndGrace(Duration.ofMinutes(2), Duration.ofSeconds(15)))
                .aggregate(
                        () -> initialSummary(SESSION_TYPE, true),
                        WindowingOrderTopology::accumulateOrder,
                        WindowingOrderTopology::mergeSummaries,
                        sessionMaterialized(SESSION_STORE))
                .suppress(Suppressed.untilWindowCloses(Suppressed.BufferConfig.unbounded())
                        .withName("session-orders-suppress"))
                .toStream()
                .filter((windowedKey, summary) -> summary != null)
                .map((windowedKey, summary) -> toOutputPair(windowedKey, summary, SESSION_TYPE, true));
    }

    /**
     * Creates a configured Avro value serde for {@link Order} records.
     *
     * @return configured {@link SpecificAvroSerde} for {@link Order}
     */
    public SpecificAvroSerde<Order> orderSerde() {
        return configuredValueSerde(schemaRegistryUrl);
    }

    /**
     * Creates a configured Avro value serde for {@link WindowedOrderSummary} records.
     *
     * @return configured {@link SpecificAvroSerde} for {@link WindowedOrderSummary}
     */
    public SpecificAvroSerde<WindowedOrderSummary> summarySerde() {
        return configuredValueSerde(schemaRegistryUrl);
    }

    /**
     * Creates a {@link SpecificAvroSerde} configured for value serialization and
     * deserialization against the given Schema Registry URL.
     *
     * @param schemaRegistryUrl Schema Registry base URL
     * @param <T>               Avro specific record type
     * @return configured value serde
     */
    public static <T extends org.apache.avro.specific.SpecificRecord> SpecificAvroSerde<T> configuredValueSerde(
            String schemaRegistryUrl) {
        SpecificAvroSerde<T> serde = new SpecificAvroSerde<>();
        serde.configure(Map.of(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl), false);
        return serde;
    }

    private Materialized<String, WindowedOrderSummary, WindowStore<Bytes, byte[]>> windowMaterialized(String storeName) {
        return Materialized.<String, WindowedOrderSummary, WindowStore<Bytes, byte[]>>as(storeName)
                .withKeySerde(Serdes.String())
                .withValueSerde(summarySerde());
    }

    private Materialized<String, WindowedOrderSummary, SessionStore<Bytes, byte[]>> sessionMaterialized(
            String storeName) {
        return Materialized.<String, WindowedOrderSummary, SessionStore<Bytes, byte[]>>as(storeName)
                .withKeySerde(Serdes.String())
                .withValueSerde(summarySerde());
    }

    private static WindowedOrderSummary initialSummary(String windowType, boolean isFinal) {
        return WindowedOrderSummary.newBuilder()
                .setKey("")
                .setWindowType(windowType)
                .setWindowStart(Instant.EPOCH)
                .setWindowEnd(Instant.EPOCH)
                .setOrderCount(0L)
                .setCurrency(DEFAULT_CURRENCY)
                .setTotalRevenue(ZERO_AMOUNT)
                .setAverageOrderValue(ZERO_AMOUNT)
                .setIsFinal(isFinal)
                .build();
    }

    private static WindowedOrderSummary accumulateOrder(String key, Order order, WindowedOrderSummary aggregate) {
        BigDecimal orderAmount = scaleAmount(order.getTotalAmount());
        long newCount = aggregate.getOrderCount() + 1L;
        BigDecimal newTotal = scaleAmount(aggregate.getTotalRevenue()).add(orderAmount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newAverage = computeAverage(newTotal, newCount);
        String currency = hasText(order.getCurrency()) ? order.getCurrency() : aggregate.getCurrency();

        return WindowedOrderSummary.newBuilder(aggregate)
                .setKey(key)
                .setOrderCount(newCount)
                .setCurrency(currency)
                .setTotalRevenue(newTotal)
                .setAverageOrderValue(newAverage)
                .build();
    }

    private static WindowedOrderSummary mergeSummaries(
            String key, WindowedOrderSummary left, WindowedOrderSummary right) {
        long mergedCount = left.getOrderCount() + right.getOrderCount();
        BigDecimal mergedTotal = scaleAmount(left.getTotalRevenue())
                .add(scaleAmount(right.getTotalRevenue()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal mergedAverage = computeAverage(mergedTotal, mergedCount);
        String currency = left.getOrderCount() > 0 && hasText(left.getCurrency())
                ? left.getCurrency()
                : right.getCurrency();

        return WindowedOrderSummary.newBuilder(left)
                .setKey(key)
                .setOrderCount(mergedCount)
                .setCurrency(currency)
                .setTotalRevenue(mergedTotal)
                .setAverageOrderValue(mergedAverage)
                .build();
    }

    private static KeyValue<String, WindowedOrderSummary> toOutputPair(
            Windowed<String> windowedKey, WindowedOrderSummary summary, String windowType, boolean isFinal) {
        BigDecimal totalRevenue = scaleAmount(summary.getTotalRevenue());
        WindowedOrderSummary finalized = WindowedOrderSummary.newBuilder()
                .setKey(windowedKey.key())
                .setWindowType(windowType)
                .setWindowStart(windowedKey.window().startTime())
                .setWindowEnd(windowedKey.window().endTime())
                .setOrderCount(summary.getOrderCount())
                .setCurrency(hasText(summary.getCurrency()) ? summary.getCurrency() : DEFAULT_CURRENCY)
                .setTotalRevenue(totalRevenue)
                .setAverageOrderValue(computeAverage(totalRevenue, summary.getOrderCount()))
                .setIsFinal(isFinal)
                .build();
        return KeyValue.pair(windowedKey.key(), finalized);
    }

    /**
     * Computes the average order value rounded to 2 decimal places using
     * {@link RoundingMode#HALF_UP}.
     *
     * @param totalRevenue total revenue amount (treated as {@code 0.00} if {@code null})
     * @param orderCount   number of orders in the window
     * @return average order value, or {@code 0.00} when {@code orderCount <= 0}
     */
    static BigDecimal computeAverage(BigDecimal totalRevenue, long orderCount) {
        if (orderCount <= 0) {
            return ZERO_AMOUNT;
        }
        return scaleAmount(totalRevenue).divide(BigDecimal.valueOf(orderCount), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scaleAmount(BigDecimal value) {
        return value == null ? ZERO_AMOUNT : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
