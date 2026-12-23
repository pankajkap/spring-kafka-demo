package dev.pk.order.avro;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Smoke tests verifying Avro serialization round-trips and generated Java type mappings for order schemas.
 */
class OrderSchemaSmokeTest {

    /**
     * Verifies that an {@link Order} containing an {@link OrderItem} round-trips with
     * {@link String}, {@link BigDecimal}, {@link Instant}, and nullable union fields preserved.
     *
     * @throws IOException if Avro serialization or deserialization fails
     */
    @Test
    void orderRoundTripsWithStringBigDecimalAndInstantTypes() throws IOException {
        Instant orderTime = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        OrderItem item = OrderItem.newBuilder()
                .setProductId("prod-101")
                .setSku("SKU-LAPTOP-1")
                .setCategory("ELECTRONICS")
                .setQuantity(2)
                .setUnitPrice(new BigDecimal("499.99"))
                .build();

        Order original = Order.newBuilder()
                .setOrderId("ord-001")
                .setCustomerId("cust-42")
                .setItems(List.of(item))
                .setStatus(OrderStatus.CREATED)
                .setChannel(OrderChannel.WEB)
                .setCurrency("USD")
                .setTotalAmount(new BigDecimal("999.98"))
                .setShippingAddress(null)
                .setPromoCode("WELCOME10")
                .setOrderTime(orderTime)
                .build();

        Order decoded = Order.fromByteBuffer(original.toByteBuffer());

        assertEquals(original, decoded);
        assertEquals(String.class, decoded.getOrderId().getClass());
        assertEquals(BigDecimal.class, decoded.getTotalAmount().getClass());
        assertEquals(new BigDecimal("999.98"), decoded.getTotalAmount());
        assertEquals(orderTime, decoded.getOrderTime());
        assertNull(decoded.getShippingAddress());
        assertEquals(1, decoded.getItems().size());
        assertEquals(new BigDecimal("499.99"), decoded.getItems().getFirst().getUnitPrice());
    }

    /**
     * Verifies that {@link OrderPaymentJoinResult} supports nullable payment fields for left and outer joins.
     *
     * @throws IOException if Avro serialization or deserialization fails
     */
    @Test
    void orderPaymentJoinResultSupportsNullableSidesForLeftAndOuterJoins() throws IOException {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        OrderPaymentJoinResult leftJoin = OrderPaymentJoinResult.newBuilder()
                .setOrderId("ord-002")
                .setJoinType("LEFT")
                .setOrderStatus(OrderStatus.CREATED)
                .setOrderAmount(new BigDecimal("120.50"))
                .setAmountMatched(false)
                .setEvaluatedAt(now)
                .build();

        OrderPaymentJoinResult decoded = OrderPaymentJoinResult.fromByteBuffer(leftJoin.toByteBuffer());

        assertEquals("LEFT", decoded.getJoinType());
        assertEquals(new BigDecimal("120.50"), decoded.getOrderAmount());
        assertNull(decoded.getPaymentId());
        assertNull(decoded.getPaymentStatus());
        assertNull(decoded.getPaymentAmount());
        assertFalse(decoded.getAmountMatched());
    }
}
