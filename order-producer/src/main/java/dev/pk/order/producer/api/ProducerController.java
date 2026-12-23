package dev.pk.order.producer.api;

import dev.pk.order.avro.Address;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderStatus;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.PaymentMethod;
import dev.pk.order.avro.PaymentStatus;
import dev.pk.order.producer.service.OrderEventProducer;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST controller exposing endpoints to publish sample scenarios, custom orders,
 * and payment events to Kafka.
 */
@RestController
@RequestMapping("/api")
public class ProducerController {

    private final OrderEventProducer producer;

    /**
     * Creates a new controller backed by the given event producer.
     *
     * @param producer service used to publish Avro and raw records to Kafka
     */
    public ProducerController(OrderEventProducer producer) {
        this.producer = producer;
    }

    /**
     * Seeds reference {@code Customer} and {@code Product} records into their compacted topics.
     *
     * @return HTTP 202 response containing the counts of published customers and products
     */
    @PostMapping("/scenarios/seed")
    public ResponseEntity<OrderEventProducer.SeedResult> seed() {
        return ResponseEntity.accepted().body(producer.seedReferenceData());
    }

    /**
     * Publishes a single randomly generated order and its associated payment outcome.
     *
     * @return HTTP 202 response containing summary details for the published order
     */
    @PostMapping("/scenarios/random")
    public ResponseEntity<Map<String, Object>> random() {
        Order order = producer.publishRandomOrderAndPayment(Instant.now());
        return ResponseEntity.accepted().body(Map.of(
                "orderId", order.getOrderId(),
                "customerId", order.getCustomerId(),
                "totalAmount", order.getTotalAmount(),
                "status", order.getStatus().name()
        ));
    }

    /**
     * Publishes a burst of randomly generated orders spaced 100 ms apart.
     *
     * @param count requested number of orders to publish (clamped to {@code [1, 200]})
     * @return HTTP 202 response reporting the actual number of orders published
     */
    @PostMapping("/scenarios/burst")
    public ResponseEntity<Map<String, Object>> burst(@RequestParam(defaultValue = "10") int count) {
        int clamped = Math.max(1, Math.min(count, 200));
        Instant now = Instant.now();
        for (int i = 0; i < clamped; i++) {
            producer.publishRandomOrderAndPayment(now.plusMillis(i * 100L));
        }
        return ResponseEntity.accepted().body(Map.of("published", clamped));
    }

    /**
     * Publishes a random order with its event timestamp shifted into the past to simulate
     * an out-of-order event.
     *
     * @param delaySeconds number of seconds to subtract from the current time
     * @return HTTP 202 response containing the order ID, shifted event time, and delay
     */
    @PostMapping("/scenarios/out-of-order")
    public ResponseEntity<Map<String, Object>> outOfOrder(@RequestParam(defaultValue = "10") long delaySeconds) {
        Instant lateTime = Instant.now().minusSeconds(delaySeconds);
        Order order = producer.publishRandomOrderAndPayment(lateTime);
        return ResponseEntity.accepted().body(Map.of(
                "orderId", order.getOrderId(),
                "orderTime", order.getOrderTime().toString(),
                "delaySeconds", delaySeconds
        ));
    }

    /**
     * Publishes a raw string payload to the orders topic to trigger deserialization DLQ handling.
     *
     * @param key Kafka record key
     * @param payload invalid non-Avro payload string
     * @return HTTP 202 response echoing the key and payload sent
     */
    @PostMapping("/scenarios/poison-pill")
    public ResponseEntity<Map<String, String>> poisonPill(
            @RequestParam(defaultValue = "poison-1") String key,
            @RequestParam(defaultValue = "not-valid-avro") String payload
    ) {
        producer.publishPoisonPill(key, payload);
        return ResponseEntity.accepted().body(Map.of("key", key, "payload", payload));
    }

    /**
     * Builds an Avro {@link Order} from the request payload (filling defaults for omitted
     * optional fields and computing {@code totalAmount} if absent) and publishes it to Kafka.
     *
     * @param request order payload to publish
     * @return HTTP 202 response containing the resulting order ID and total amount
     */
    @PostMapping("/orders")
    public ResponseEntity<Map<String, Object>> publishOrder(@RequestBody OrderRequest request) {
        Instant orderTime = (request.orderTime() != null ? request.orderTime() : Instant.now())
                .truncatedTo(ChronoUnit.MILLIS);
        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.newBuilder()
                        .setProductId(i.productId())
                        .setSku(i.sku())
                        .setCategory(i.category())
                        .setQuantity(i.quantity())
                        .setUnitPrice(i.unitPrice().setScale(2, RoundingMode.HALF_UP))
                        .build())
                .toList();

        BigDecimal total = request.totalAmount() != null
                ? request.totalAmount().setScale(2, RoundingMode.HALF_UP)
                : items.stream()
                        .map(i -> i.getUnitPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .setScale(2, RoundingMode.HALF_UP);

        Address address = request.shippingAddress() == null
                ? null
                : Address.newBuilder()
                        .setStreet(request.shippingAddress().street())
                        .setCity(request.shippingAddress().city())
                        .setState(request.shippingAddress().state())
                        .setPostalCode(request.shippingAddress().postalCode())
                        .setCountry(request.shippingAddress().country())
                        .build();

        Order order = Order.newBuilder()
                .setOrderId(request.orderId() != null ? request.orderId() : UUID.randomUUID().toString())
                .setCustomerId(request.customerId())
                .setItems(items)
                .setStatus(request.status() != null ? request.status() : OrderStatus.CREATED)
                .setChannel(request.channel() != null ? request.channel() : OrderChannel.WEB)
                .setCurrency(request.currency() != null ? request.currency() : "USD")
                .setTotalAmount(total)
                .setShippingAddress(address)
                .setPromoCode(request.promoCode())
                .setOrderTime(orderTime)
                .build();

        producer.publishOrder(order);
        return ResponseEntity.accepted().body(Map.of(
                "orderId", order.getOrderId(),
                "totalAmount", order.getTotalAmount()
        ));
    }

    /**
     * Builds an Avro {@link PaymentEvent} from the request payload (filling defaults for
     * omitted optional fields) and publishes it to Kafka.
     *
     * @param request payment payload to publish
     * @return HTTP 202 response containing the resulting payment ID and order ID
     */
    @PostMapping("/payments")
    public ResponseEntity<Map<String, Object>> publishPayment(@RequestBody PaymentRequest request) {
        PaymentEvent payment = PaymentEvent.newBuilder()
                .setPaymentId(request.paymentId() != null ? request.paymentId() : UUID.randomUUID().toString())
                .setOrderId(request.orderId())
                .setAmount(request.amount().setScale(2, RoundingMode.HALF_UP))
                .setCurrency(request.currency() != null ? request.currency() : "USD")
                .setMethod(request.method() != null ? request.method() : PaymentMethod.CARD)
                .setStatus(request.status() != null ? request.status() : PaymentStatus.CAPTURED)
                .setFailureReason(request.failureReason())
                .setEventTime((request.eventTime() != null ? request.eventTime() : Instant.now())
                        .truncatedTo(ChronoUnit.MILLIS))
                .build();

        producer.publishPayment(payment);
        return ResponseEntity.accepted().body(Map.of(
                "paymentId", payment.getPaymentId(),
                "orderId", payment.getOrderId()
        ));
    }

    /**
     * Request payload for publishing a custom {@link Order}.
     *
     * @param orderId optional order identifier; a random UUID is generated when {@code null}
     * @param customerId identifier of the customer placing the order
     * @param items line items included in the order
     * @param status optional order status; defaults to {@link OrderStatus#CREATED}
     * @param channel optional order channel; defaults to {@link OrderChannel#WEB}
     * @param currency optional ISO currency code; defaults to {@code "USD"}
     * @param totalAmount optional order total; computed from line items when {@code null}
     * @param shippingAddress optional shipping address
     * @param promoCode optional promotional code
     * @param orderTime optional event timestamp; defaults to the current instant
     */
    public record OrderRequest(
            String orderId,
            String customerId,
            List<OrderItemRequest> items,
            OrderStatus status,
            OrderChannel channel,
            String currency,
            BigDecimal totalAmount,
            AddressRequest shippingAddress,
            String promoCode,
            Instant orderTime
    ) {}

    /**
     * Request payload representing a single line item within an {@link OrderRequest}.
     *
     * @param productId product identifier
     * @param sku stock-keeping unit code
     * @param category product category
     * @param quantity item quantity ordered
     * @param unitPrice price per unit (scaled to 2 decimal places using {@link RoundingMode#HALF_UP})
     */
    public record OrderItemRequest(
            String productId,
            String sku,
            String category,
            int quantity,
            BigDecimal unitPrice
    ) {}

    /**
     * Request payload representing a shipping address within an {@link OrderRequest}.
     *
     * @param street street address line
     * @param city city name
     * @param state state or region code
     * @param postalCode postal or ZIP code
     * @param country country code
     */
    public record AddressRequest(
            String street,
            String city,
            String state,
            String postalCode,
            String country
    ) {}

    /**
     * Request payload for publishing a custom {@link PaymentEvent}.
     *
     * @param paymentId optional payment identifier; a random UUID is generated when {@code null}
     * @param orderId identifier of the associated order
     * @param amount payment amount (scaled to 2 decimal places using {@link RoundingMode#HALF_UP})
     * @param currency optional ISO currency code; defaults to {@code "USD"}
     * @param method optional payment method; defaults to {@link PaymentMethod#CARD}
     * @param status optional payment status; defaults to {@link PaymentStatus#CAPTURED}
     * @param failureReason optional reason when payment fails or is declined
     * @param eventTime optional event timestamp; defaults to the current instant
     */
    public record PaymentRequest(
            String paymentId,
            String orderId,
            BigDecimal amount,
            String currency,
            PaymentMethod method,
            PaymentStatus status,
            String failureReason,
            Instant eventTime
    ) {}
}
