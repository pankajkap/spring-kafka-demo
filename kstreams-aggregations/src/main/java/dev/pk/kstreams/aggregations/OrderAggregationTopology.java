package dev.pk.kstreams.aggregations;

import dev.pk.order.avro.CustomerOrderStats;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderStatus;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;
import java.util.function.Function;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.utils.Bytes;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.state.KeyValueStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Cloud Stream Kafka Streams topology definitions for stateful order aggregations:
 * customer totals, order counts by channel, and latest order per customer.
 */
@Configuration
public class OrderAggregationTopology {

    /** State store holding aggregated {@link CustomerOrderStats} keyed by customer ID. */
    public static final String CUSTOMER_ORDER_STATS_STORE = "customer-order-stats-store";
    /** State store holding total order counts keyed by channel name. */
    public static final String ORDERS_BY_CHANNEL_COUNT_STORE = "orders-by-channel-count-store";
    /** State store holding the most recent {@link Order} per customer keyed by customer ID. */
    public static final String LATEST_CUSTOMER_ORDER_STORE = "latest-customer-order-store";

    private final String schemaRegistryUrl;

    /**
     * Creates the aggregation topology configuration pointing Avro serdes at the given
     * Schema Registry URL.
     *
     * @param schemaRegistryUrl Schema Registry base URL used to configure Avro serdes
     */
    public OrderAggregationTopology(
            @Value("${spring.cloud.stream.kafka.streams.binder.configuration.schema.registry.url:http://localhost:8082}")
            String schemaRegistryUrl) {
        this.schemaRegistryUrl = schemaRegistryUrl;
    }

    /**
     * Creates a value {@link SpecificAvroSerde} configured for the specified Schema Registry URL.
     *
     * @param <T> Avro {@link SpecificRecord} value type
     * @param schemaRegistryUrl Schema Registry base URL (or {@code mock://...} URL in tests)
     * @return configured Avro value serde
     */
    public static <T extends SpecificRecord> SpecificAvroSerde<T> createAvroSerde(String schemaRegistryUrl) {
        SpecificAvroSerde<T> serde = new SpecificAvroSerde<>();
        serde.configure(
                Map.of(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl),
                false);
        return serde;
    }

    /**
     * Defines the stateful aggregation that ignores null, cancelled, and failed orders and
     * accumulates per-customer order statistics into {@value #CUSTOMER_ORDER_STATS_STORE}.
     *
     * @return stream function emitting updated {@link CustomerOrderStats} keyed by customer ID
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, CustomerOrderStats>> aggregateCustomerOrders() {
        SpecificAvroSerde<Order> orderSerde = createAvroSerde(schemaRegistryUrl);
        SpecificAvroSerde<CustomerOrderStats> statsSerde = createAvroSerde(schemaRegistryUrl);
        return orders -> orders
                .filter((key, order) -> order != null
                        && order.getStatus() != OrderStatus.CANCELLED
                        && order.getStatus() != OrderStatus.FAILED)
                .selectKey((key, order) -> order.getCustomerId())
                .groupByKey(Grouped.with(Serdes.String(), orderSerde))
                .aggregate(
                        OrderAggregationTopology::initialStats,
                        OrderAggregationTopology::accumulateOrder,
                        Materialized.<String, CustomerOrderStats, KeyValueStore<Bytes, byte[]>>as(
                                        CUSTOMER_ORDER_STATS_STORE)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(statsSerde))
                .toStream();
    }

    /**
     * Defines the stateful count that groups orders by channel name and materializes running
     * counts into {@value #ORDERS_BY_CHANNEL_COUNT_STORE}.
     *
     * @return stream function emitting updated counts keyed by channel name
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, Long>> countOrdersByChannel() {
        SpecificAvroSerde<Order> orderSerde = createAvroSerde(schemaRegistryUrl);
        return orders -> orders
                .groupBy(
                        (key, order) -> order.getChannel().name(),
                        Grouped.with(Serdes.String(), orderSerde))
                .count(Materialized.<String, Long, KeyValueStore<Bytes, byte[]>>as(
                                ORDERS_BY_CHANNEL_COUNT_STORE)
                        .withKeySerde(Serdes.String())
                        .withValueSerde(Serdes.Long()))
                .toStream();
    }

    /**
     * Defines the stateful reduction that keeps the order with the latest {@code orderTime}
     * for each customer (ties favor the incoming order) in {@value #LATEST_CUSTOMER_ORDER_STORE}.
     *
     * @return stream function emitting the latest {@link Order} keyed by customer ID
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, Order>> latestOrderByCustomer() {
        SpecificAvroSerde<Order> orderSerde = createAvroSerde(schemaRegistryUrl);
        return orders -> orders
                .selectKey((key, order) -> order.getCustomerId())
                .groupByKey(Grouped.with(Serdes.String(), orderSerde))
                .reduce(
                        (existing, incoming) -> incoming.getOrderTime().isBefore(existing.getOrderTime())
                                ? existing
                                : incoming,
                        Materialized.<String, Order, KeyValueStore<Bytes, byte[]>>as(
                                        LATEST_CUSTOMER_ORDER_STORE)
                                .withKeySerde(Serdes.String())
                                .withValueSerde(orderSerde))
                .toStream();
    }

    private static CustomerOrderStats initialStats() {
        return CustomerOrderStats.newBuilder()
                .setCustomerId("")
                .setOrderCount(0L)
                .setTotalItems(0L)
                .setCurrency("USD")
                .setTotalSpent(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .setLastOrderId(null)
                .setLastOrderTime(null)
                .build();
    }

    private static CustomerOrderStats accumulateOrder(
            String customerId,
            Order order,
            CustomerOrderStats aggregate) {
        long itemQuantity = order.getItems().stream()
                .mapToLong(OrderItem::getQuantity)
                .sum();
        BigDecimal updatedTotal = aggregate.getTotalSpent()
                .add(order.getTotalAmount())
                .setScale(2, RoundingMode.HALF_UP);

        Instant existingTime = aggregate.getLastOrderTime();
        boolean isLatest = existingTime == null || !order.getOrderTime().isBefore(existingTime);

        return CustomerOrderStats.newBuilder()
                .setCustomerId(customerId)
                .setOrderCount(aggregate.getOrderCount() + 1)
                .setTotalItems(aggregate.getTotalItems() + itemQuantity)
                .setCurrency(isLatest ? order.getCurrency() : aggregate.getCurrency())
                .setTotalSpent(updatedTotal)
                .setLastOrderId(isLatest ? order.getOrderId() : aggregate.getLastOrderId())
                .setLastOrderTime(isLatest ? order.getOrderTime() : existingTime)
                .build();
    }
}
