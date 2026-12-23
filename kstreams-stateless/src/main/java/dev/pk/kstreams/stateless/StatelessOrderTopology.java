package dev.pk.kstreams.stateless;

import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderLineItemEvent;
import dev.pk.order.avro.OrderStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import org.apache.kafka.streams.kstream.Branched;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.Named;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Cloud Stream Kafka Streams topology definitions for stateless order filtering,
 * normalization, branching, and line-item explosion.
 */
@Configuration
public class StatelessOrderTopology {

    /** Minimum inclusive order total classified as high-value. */
    static final BigDecimal HIGH_VALUE_THRESHOLD = new BigDecimal("500");

    /**
     * Defines the stream function that retains active orders with positive totals and items,
     * then normalizes their currency and promo code.
     *
     * @return stateless transformation function producing normalized valid orders
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, Order>> filterAndTransformOrders() {
        return StatelessOrderTopology::buildFilterAndTransform;
    }

    /**
     * Defines the stream function that splits orders into high-value, standard, and
     * cancelled-or-failed branches.
     *
     * @return branching function returning streams ordered as
     *     {@code [high-value, standard, cancelled-or-failed]}
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, Order>[]> branchOrders() {
        return StatelessOrderTopology::buildBranchOrders;
    }

    /**
     * Defines the stream function that flattens each order into one event per line item.
     *
     * @return flat-mapping function producing {@link OrderLineItemEvent} records
     */
    @Bean
    public Function<KStream<String, Order>, KStream<String, OrderLineItemEvent>> explodeLineItems() {
        return StatelessOrderTopology::buildExplodeLineItems;
    }

    /**
     * Filters out null, non-positive, empty, cancelled, or failed orders and normalizes
     * currency and promo code values to uppercase.
     *
     * @param orders input stream of raw orders
     * @return stream of valid normalized orders
     */
    static KStream<String, Order> buildFilterAndTransform(KStream<String, Order> orders) {
        return orders
                .filter((key, order) -> hasPositiveTotalAndItems(order))
                .filterNot((key, order) -> isCancelledOrFailed(order))
                .mapValues(StatelessOrderTopology::normalizeOrder);
    }

    /**
     * Splits orders using {@link KStream#split(Named)} and returns the resulting branches in a
     * fixed index order: index {@code 0} for active orders with total {@code >= 500},
     * index {@code 1} for active orders with total {@code < 500}, and index {@code 2} as the
     * default branch (cancelled, failed, or otherwise unmatched orders).
     *
     * @param orders input stream of orders
     * @return three-element array ordered as {@code [high-value, standard, cancelled-or-failed]}
     */
    @SuppressWarnings("unchecked")
    static KStream<String, Order>[] buildBranchOrders(KStream<String, Order> orders) {
        Map<String, KStream<String, Order>> branches = orders
                .split(Named.as("order-branch-"))
                .branch(
                        (key, order) -> isActive(order)
                                && order.getTotalAmount() != null
                                && order.getTotalAmount().compareTo(HIGH_VALUE_THRESHOLD) >= 0,
                        Branched.as("high-value"))
                .branch(
                        (key, order) -> isActive(order)
                                && order.getTotalAmount() != null
                                && order.getTotalAmount().compareTo(HIGH_VALUE_THRESHOLD) < 0,
                        Branched.as("standard"))
                .defaultBranch(Branched.as("cancelled-or-failed"));

        return new KStream[] {
                branches.get("order-branch-high-value"),
                branches.get("order-branch-standard"),
                branches.get("order-branch-cancelled-or-failed")
        };
    }

    /**
     * Expands each order into one {@link OrderLineItemEvent} per contained item, preserving
     * the original record key and computing each item's rounded line total.
     *
     * @param orders input stream of orders
     * @return stream of line-item events (empty orders emit no records)
     */
    static KStream<String, OrderLineItemEvent> buildExplodeLineItems(KStream<String, Order> orders) {
        return orders.flatMapValues(StatelessOrderTopology::toLineItemEvents);
    }

    private static boolean hasPositiveTotalAndItems(Order order) {
        return order != null
                && order.getTotalAmount() != null
                && order.getTotalAmount().compareTo(BigDecimal.ZERO) > 0
                && order.getItems() != null
                && !order.getItems().isEmpty();
    }

    private static boolean isCancelledOrFailed(Order order) {
        return order.getStatus() == OrderStatus.CANCELLED
                || order.getStatus() == OrderStatus.FAILED;
    }

    private static boolean isActive(Order order) {
        return order != null
                && order.getStatus() != null
                && !isCancelledOrFailed(order);
    }

    private static Order normalizeOrder(Order order) {
        String normalizedCurrency = order.getCurrency().toUpperCase(Locale.ROOT);
        String normalizedPromoCode = order.getPromoCode() == null
                ? null
                : order.getPromoCode().trim().toUpperCase(Locale.ROOT);

        return Order.newBuilder(order)
                .setCurrency(normalizedCurrency)
                .setPromoCode(normalizedPromoCode)
                .build();
    }

    private static List<OrderLineItemEvent> toLineItemEvents(Order order) {
        if (order == null || order.getItems() == null || order.getItems().isEmpty()) {
            return List.of();
        }

        List<OrderLineItemEvent> events = new ArrayList<>(order.getItems().size());
        for (OrderItem item : order.getItems()) {
            BigDecimal lineTotal = item.getUnitPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);

            events.add(OrderLineItemEvent.newBuilder()
                    .setOrderId(order.getOrderId())
                    .setCustomerId(order.getCustomerId())
                    .setProductId(item.getProductId())
                    .setSku(item.getSku())
                    .setCategory(item.getCategory())
                    .setQuantity(item.getQuantity())
                    .setCurrency(order.getCurrency())
                    .setUnitPrice(item.getUnitPrice())
                    .setLineTotal(lineTotal)
                    .setChannel(order.getChannel())
                    .setOrderTime(order.getOrderTime())
                    .build());
        }
        return events;
    }
}
