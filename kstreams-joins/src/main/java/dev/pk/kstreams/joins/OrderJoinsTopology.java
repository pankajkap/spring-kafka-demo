package dev.pk.kstreams.joins;

import dev.pk.order.avro.Customer;
import dev.pk.order.avro.EnrichedOrder;
import dev.pk.order.avro.EnrichedOrderItem;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderLineItemEvent;
import dev.pk.order.avro.OrderPaymentJoinResult;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.Product;
import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.streams.serdes.avro.SpecificAvroSerde;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.kstream.GlobalKTable;
import org.apache.kafka.streams.kstream.JoinWindows;
import org.apache.kafka.streams.kstream.Joined;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.StreamJoined;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Spring Cloud Stream Kafka Streams topology configuration demonstrating
 * {@code KStream}-{@code KStream} (inner, left, outer), {@code KStream}-{@code KTable},
 * and {@code KStream}-{@code GlobalKTable} joins over order domain events.
 */
@Configuration
public class OrderJoinsTopology {

    /** Symmetric time difference window for order-to-payment stream joins. */
    public static final Duration JOIN_WINDOW = Duration.ofMinutes(5);
    /** Grace period applied to left and outer order-to-payment stream joins. */
    public static final Duration JOIN_GRACE = Duration.ofSeconds(10);

    /** Join type label for inner stream-stream joins. */
    public static final String JOIN_TYPE_INNER = "INNER";
    /** Join type label for left stream-stream joins. */
    public static final String JOIN_TYPE_LEFT = "LEFT";
    /** Join type label for outer stream-stream joins. */
    public static final String JOIN_TYPE_OUTER = "OUTER";

    private final String schemaRegistryUrl;

    /**
     * Creates the topology configuration using the given Confluent Schema Registry URL.
     *
     * @param schemaRegistryUrl Schema Registry base URL used to configure Avro value serdes
     */
    public OrderJoinsTopology(
            @Value("${spring.cloud.stream.kafka.streams.binder.configuration.schema.registry.url:${SCHEMA_REGISTRY_URL:http://localhost:8082}}")
            String schemaRegistryUrl) {
        this.schemaRegistryUrl = schemaRegistryUrl;
    }

    /**
     * Inner-joins orders and payments within {@link #JOIN_WINDOW} with no grace period.
     *
     * @return join function producing {@link OrderPaymentJoinResult} records for matched pairs
     */
    @Bean
    public BiFunction<KStream<String, Order>, KStream<String, PaymentEvent>, KStream<String, OrderPaymentJoinResult>>
            innerJoinOrderPayment() {
        return (orders, payments) -> orders.join(
                payments,
                (order, payment) -> toJoinResult(order, payment, JOIN_TYPE_INNER),
                JoinWindows.ofTimeDifferenceWithNoGrace(JOIN_WINDOW),
                StreamJoined.with(Serdes.String(), this.<Order>valueSerde(), this.<PaymentEvent>valueSerde())
                        .withName("order-payment-inner-join")
                        .withStoreName("order-payment-inner-join-store")
        );
    }

    /**
     * Left-joins orders with payments within {@link #JOIN_WINDOW} and {@link #JOIN_GRACE},
     * emitting unmatched orders with {@code null} payment fields.
     *
     * @return join function producing {@link OrderPaymentJoinResult} records
     */
    @Bean
    public BiFunction<KStream<String, Order>, KStream<String, PaymentEvent>, KStream<String, OrderPaymentJoinResult>>
            leftJoinOrderPayment() {
        return (orders, payments) -> orders.leftJoin(
                payments,
                (order, payment) -> toJoinResult(order, payment, JOIN_TYPE_LEFT),
                JoinWindows.ofTimeDifferenceAndGrace(JOIN_WINDOW, JOIN_GRACE),
                StreamJoined.with(Serdes.String(), this.<Order>valueSerde(), this.<PaymentEvent>valueSerde())
                        .withName("order-payment-left-join")
                        .withStoreName("order-payment-left-join-store")
        );
    }

    /**
     * Outer-joins orders and payments within {@link #JOIN_WINDOW} and {@link #JOIN_GRACE},
     * emitting unmatched records from either side with {@code null} fields for the missing side.
     *
     * @return join function producing {@link OrderPaymentJoinResult} records
     */
    @Bean
    public BiFunction<KStream<String, Order>, KStream<String, PaymentEvent>, KStream<String, OrderPaymentJoinResult>>
            outerJoinOrderPayment() {
        return (orders, payments) -> orders.outerJoin(
                payments,
                (order, payment) -> toJoinResult(order, payment, JOIN_TYPE_OUTER),
                JoinWindows.ofTimeDifferenceAndGrace(JOIN_WINDOW, JOIN_GRACE),
                StreamJoined.with(Serdes.String(), this.<Order>valueSerde(), this.<PaymentEvent>valueSerde())
                        .withName("order-payment-outer-join")
                        .withStoreName("order-payment-outer-join-store")
        );
    }

    /**
     * Re-keys orders by {@code customerId} and left-joins them with the customer
     * {@link KTable} to produce {@link EnrichedOrder} records.
     *
     * @return join function enriching orders with optional customer details
     */
    @Bean
    public BiFunction<KStream<String, Order>, KTable<String, Customer>, KStream<String, EnrichedOrder>>
            joinOrderWithCustomer() {
        return (orders, customers) -> orders
                .selectKey((orderId, order) -> order.getCustomerId(), Named.as("rekey-order-by-customer"))
                .leftJoin(
                        customers,
                        OrderJoinsTopology::toEnrichedOrder,
                        Joined.with(Serdes.String(), this.<Order>valueSerde(), this.<Customer>valueSerde())
                                .withName("order-customer-left-join")
                );
    }

    /**
     * Left-joins order line item events with the product {@link GlobalKTable} using
     * {@code item.getProductId()} as the foreign key extractor.
     *
     * @return join function enriching order line items with optional product details
     */
    @Bean
    public BiFunction<KStream<String, OrderLineItemEvent>, GlobalKTable<String, Product>, KStream<String, EnrichedOrderItem>>
            joinOrderItemWithProduct() {
        return (orderItems, products) -> orderItems.leftJoin(
                products,
                (orderKey, item) -> item.getProductId(),
                OrderJoinsTopology::toEnrichedOrderItem,
                Named.as("order-item-product-left-join")
        );
    }

    private <T extends SpecificRecord> SpecificAvroSerde<T> valueSerde() {
        SpecificAvroSerde<T> serde = new SpecificAvroSerde<>();
        serde.configure(Map.of(AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl), false);
        return serde;
    }

    private static OrderPaymentJoinResult toJoinResult(Order order, PaymentEvent payment, String joinType) {
        boolean amountMatched = order != null
                && payment != null
                && order.getTotalAmount().compareTo(payment.getAmount()) == 0;

        return OrderPaymentJoinResult.newBuilder()
                .setOrderId(order != null ? order.getOrderId() : payment.getOrderId())
                .setJoinType(joinType)
                .setOrderStatus(order != null ? order.getStatus() : null)
                .setOrderAmount(order != null ? order.getTotalAmount() : null)
                .setPaymentId(payment != null ? payment.getPaymentId() : null)
                .setPaymentStatus(payment != null ? payment.getStatus() : null)
                .setPaymentAmount(payment != null ? payment.getAmount() : null)
                .setPaymentMethod(payment != null ? payment.getMethod() : null)
                .setFailureReason(payment != null ? payment.getFailureReason() : null)
                .setCurrency(order != null ? order.getCurrency() : payment.getCurrency())
                .setAmountMatched(amountMatched)
                .setEvaluatedAt(evaluatedAt(order, payment))
                .build();
    }

    private static Instant evaluatedAt(Order order, PaymentEvent payment) {
        if (order != null && payment != null) {
            return order.getOrderTime().isAfter(payment.getEventTime())
                    ? order.getOrderTime()
                    : payment.getEventTime();
        }
        return order != null ? order.getOrderTime() : payment.getEventTime();
    }

    private static EnrichedOrder toEnrichedOrder(Order order, Customer customer) {
        return EnrichedOrder.newBuilder()
                .setOrderId(order.getOrderId())
                .setCustomerId(order.getCustomerId())
                .setCustomerName(customer != null ? customer.getFullName() : null)
                .setCustomerTier(customer != null ? customer.getTier() : null)
                .setCustomerRegion(customer != null ? customer.getRegion() : null)
                .setItemCount(order.getItems().size())
                .setTotalAmount(order.getTotalAmount())
                .setCurrency(order.getCurrency())
                .setStatus(order.getStatus())
                .setChannel(order.getChannel())
                .setOrderTime(order.getOrderTime())
                .build();
    }

    private static EnrichedOrderItem toEnrichedOrderItem(OrderLineItemEvent item, Product product) {
        return EnrichedOrderItem.newBuilder()
                .setOrderId(item.getOrderId())
                .setProductId(item.getProductId())
                .setProductName(product != null ? product.getName() : null)
                .setSku(item.getSku())
                .setCategory(item.getCategory())
                .setQuantity(item.getQuantity())
                .setCurrency(item.getCurrency())
                .setLineTotal(item.getLineTotal())
                .setInStock(product != null ? product.getInStock() : null)
                .setOrderTime(item.getOrderTime())
                .build();
    }
}
