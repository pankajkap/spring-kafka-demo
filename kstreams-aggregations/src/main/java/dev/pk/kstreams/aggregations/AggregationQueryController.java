package dev.pk.kstreams.aggregations;

import dev.pk.order.avro.CustomerOrderStats;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderItem;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlyKeyValueStore;
import org.springframework.cloud.stream.binder.kafka.streams.InteractiveQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing Kafka Streams interactive query endpoints over the materialized
 * order aggregation state stores.
 */
@RestController
@RequestMapping("/api/stats")
public class AggregationQueryController {

    private final InteractiveQueryService interactiveQueryService;

    /**
     * Creates a controller backed by the given Kafka Streams interactive query service.
     *
     * @param interactiveQueryService service used to look up queryable local state stores
     */
    public AggregationQueryController(InteractiveQueryService interactiveQueryService) {
        this.interactiveQueryService = interactiveQueryService;
    }

    /**
     * Returns aggregated order statistics for a single customer.
     *
     * @param customerId identifier of the customer to look up
     * @return HTTP 200 with the customer's stats, or HTTP 404 if not present in the store
     */
    @GetMapping("/customers/{customerId}")
    public ResponseEntity<CustomerStatsResponse> getCustomerStats(@PathVariable String customerId) {
        ReadOnlyKeyValueStore<String, CustomerOrderStats> store =
                interactiveQueryService.getQueryableStore(
                        OrderAggregationTopology.CUSTOMER_ORDER_STATS_STORE,
                        QueryableStoreTypes.keyValueStore());
        CustomerOrderStats stats = store.get(customerId);
        if (stats == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(CustomerStatsResponse.from(stats));
    }

    /**
     * Returns aggregated order statistics for all customers currently held in the store.
     *
     * @return list of customer statistics responses
     */
    @GetMapping("/customers")
    public List<CustomerStatsResponse> getAllCustomerStats() {
        ReadOnlyKeyValueStore<String, CustomerOrderStats> store =
                interactiveQueryService.getQueryableStore(
                        OrderAggregationTopology.CUSTOMER_ORDER_STATS_STORE,
                        QueryableStoreTypes.keyValueStore());
        List<CustomerStatsResponse> results = new ArrayList<>();
        try (KeyValueIterator<String, CustomerOrderStats> iterator = store.all()) {
            while (iterator.hasNext()) {
                KeyValue<String, CustomerOrderStats> entry = iterator.next();
                results.add(CustomerStatsResponse.from(entry.value));
            }
        }
        return results;
    }

    /**
     * Returns order counts grouped by channel name, sorted alphabetically by channel.
     *
     * @return map of channel name to total order count
     */
    @GetMapping("/channels")
    public Map<String, Long> getChannelCounts() {
        ReadOnlyKeyValueStore<String, Long> store =
                interactiveQueryService.getQueryableStore(
                        OrderAggregationTopology.ORDERS_BY_CHANNEL_COUNT_STORE,
                        QueryableStoreTypes.keyValueStore());
        Map<String, Long> counts = new TreeMap<>();
        try (KeyValueIterator<String, Long> iterator = store.all()) {
            while (iterator.hasNext()) {
                KeyValue<String, Long> entry = iterator.next();
                counts.put(entry.key, entry.value);
            }
        }
        return counts;
    }

    /**
     * Returns the latest order recorded for a single customer based on order event time.
     *
     * @param customerId identifier of the customer to look up
     * @return HTTP 200 with the latest order summary, or HTTP 404 if not present in the store
     */
    @GetMapping("/customers/{customerId}/latest-order")
    public ResponseEntity<LatestOrderResponse> getLatestCustomerOrder(@PathVariable String customerId) {
        ReadOnlyKeyValueStore<String, Order> store =
                interactiveQueryService.getQueryableStore(
                        OrderAggregationTopology.LATEST_CUSTOMER_ORDER_STORE,
                        QueryableStoreTypes.keyValueStore());
        Order order = store.get(customerId);
        if (order == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(LatestOrderResponse.from(order));
    }

    /**
     * JSON response representation of a customer's aggregated {@link CustomerOrderStats}.
     *
     * @param customerId identifier of the customer
     * @param orderCount total number of non-cancelled, non-failed orders
     * @param totalItems sum of item quantities across counted orders
     * @param currency currency code of the latest counted order
     * @param totalSpent cumulative total amount spent across counted orders
     * @param lastOrderId identifier of the most recent counted order, or {@code null}
     * @param lastOrderTime timestamp of the most recent counted order, or {@code null}
     */
    public record CustomerStatsResponse(
            String customerId,
            long orderCount,
            long totalItems,
            String currency,
            BigDecimal totalSpent,
            String lastOrderId,
            Instant lastOrderTime) {

        /**
         * Maps an Avro {@link CustomerOrderStats} record to its API response DTO.
         *
         * @param stats Avro customer statistics record
         * @return corresponding response DTO
         */
        static CustomerStatsResponse from(CustomerOrderStats stats) {
            return new CustomerStatsResponse(
                    stats.getCustomerId(),
                    stats.getOrderCount(),
                    stats.getTotalItems(),
                    stats.getCurrency(),
                    stats.getTotalSpent(),
                    stats.getLastOrderId(),
                    stats.getLastOrderTime());
        }
    }

    /**
     * JSON response representation of a customer's latest {@link Order}.
     *
     * @param orderId identifier of the order
     * @param customerId identifier of the customer
     * @param status order status name
     * @param channel order channel name
     * @param currency currency code of the order
     * @param totalAmount total monetary amount of the order
     * @param itemCount number of line items in the order
     * @param totalQuantity sum of quantities across all line items
     * @param promoCode optional promotional code applied to the order
     * @param orderTime event timestamp of the order
     */
    public record LatestOrderResponse(
            String orderId,
            String customerId,
            String status,
            String channel,
            String currency,
            BigDecimal totalAmount,
            int itemCount,
            int totalQuantity,
            String promoCode,
            Instant orderTime) {

        /**
         * Maps an Avro {@link Order} record to its API response DTO.
         *
         * @param order Avro order record
         * @return corresponding response DTO
         */
        static LatestOrderResponse from(Order order) {
            int totalQuantity = order.getItems().stream()
                    .mapToInt(OrderItem::getQuantity)
                    .sum();
            return new LatestOrderResponse(
                    order.getOrderId(),
                    order.getCustomerId(),
                    order.getStatus().name(),
                    order.getChannel().name(),
                    order.getCurrency(),
                    order.getTotalAmount(),
                    order.getItems().size(),
                    totalQuantity,
                    order.getPromoCode(),
                    order.getOrderTime());
        }
    }
}
