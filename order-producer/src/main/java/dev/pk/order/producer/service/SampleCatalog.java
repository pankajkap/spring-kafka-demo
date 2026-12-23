package dev.pk.order.producer.service;

import dev.pk.order.avro.Address;
import dev.pk.order.avro.Customer;
import dev.pk.order.avro.CustomerTier;
import dev.pk.order.avro.Order;
import dev.pk.order.avro.OrderChannel;
import dev.pk.order.avro.OrderItem;
import dev.pk.order.avro.OrderStatus;
import dev.pk.order.avro.PaymentEvent;
import dev.pk.order.avro.PaymentMethod;
import dev.pk.order.avro.PaymentStatus;
import dev.pk.order.avro.Product;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Factory for sample {@link Customer}, {@link Product}, {@link Order}, and {@link PaymentEvent}
 * Avro records used when seeding topics and generating test traffic.
 */
public final class SampleCatalog {

    private static final List<String> PROMO_CODES = List.of("WELCOME10", "SAVE20", "FREESHIP", "VIP15");
    private static final OrderChannel[] CHANNELS = OrderChannel.values();
    private static final PaymentMethod[] PAYMENT_METHODS = PaymentMethod.values();

    private SampleCatalog() {}

    /**
     * Returns the fixed list of sample customers stamped with the current millisecond timestamp.
     *
     * @return list of sample {@link Customer} records
     */
    public static List<Customer> customers() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return List.of(
                customer("cust-1", "Aarav Mehta", "aarav@example.com", CustomerTier.PLATINUM, "US-EAST", now),
                customer("cust-2", "Maya Lin", "maya@example.com", CustomerTier.GOLD, "US-WEST", now),
                customer("cust-3", "Liam O'Connor", "liam@example.com", CustomerTier.SILVER, "EU-WEST", now),
                customer("cust-4", "Sofia Rossi", "sofia@example.com", CustomerTier.STANDARD, "EU-CENTRAL", now),
                customer("cust-5", "Noah Patel", "noah@example.com", CustomerTier.GOLD, "AP-SOUTH", now),
                customer("cust-6", "Chloe Martin", "chloe@example.com", CustomerTier.STANDARD, "US-EAST", now)
        );
    }

    /**
     * Returns the fixed list of sample products stamped with the current millisecond timestamp.
     *
     * @return list of sample {@link Product} records
     */
    public static List<Product> products() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return List.of(
                product("prod-1", "SKU-LAP-001", "Ultrabook 14", "ELECTRONICS", "899.99", true, now),
                product("prod-2", "SKU-HDP-002", "Noise-Canceling Headphones", "ELECTRONICS", "199.50", true, now),
                product("prod-3", "SKU-BOK-003", "Designing Data-Intensive Apps", "BOOKS", "49.95", true, now),
                product("prod-4", "SKU-COF-004", "Espresso Grinder", "HOME", "149.00", true, now),
                product("prod-5", "SKU-JKT-005", "Rain Shell Jacket", "APPAREL", "129.00", true, now),
                product("prod-6", "SKU-KBD-006", "Mechanical Keyboard", "ELECTRONICS", "169.99", false, now),
                product("prod-7", "SKU-MUG-007", "Insulated Travel Mug", "HOME", "28.50", true, now),
                product("prod-8", "SKU-TEA-008", "Artisan Matcha Tin", "GROCERY", "24.00", true, now)
        );
    }

    /**
     * Builds a random {@link Order} with 1 to 4 line items drawn from {@link #products()},
     * a random customer from {@link #customers()}, optional promo code, and optional address.
     *
     * @param orderTime event timestamp assigned to the order (truncated to milliseconds)
     * @return generated {@link Order} record
     */
    public static Order randomOrder(Instant orderTime) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        List<Customer> customers = customers();
        List<Product> products = products();

        Customer customer = customers.get(rng.nextInt(customers.size()));
        int itemCount = rng.nextInt(1, 5);
        List<OrderItem> items = new ArrayList<>(itemCount);
        BigDecimal total = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        for (int i = 0; i < itemCount; i++) {
            Product product = products.get(rng.nextInt(products.size()));
            int qty = rng.nextInt(1, 4);
            BigDecimal lineTotal = product.getUnitPrice()
                    .multiply(BigDecimal.valueOf(qty))
                    .setScale(2, RoundingMode.HALF_UP);
            total = total.add(lineTotal);
            items.add(OrderItem.newBuilder()
                    .setProductId(product.getProductId())
                    .setSku(product.getSku())
                    .setCategory(product.getCategory())
                    .setQuantity(qty)
                    .setUnitPrice(product.getUnitPrice())
                    .build());
        }

        OrderStatus status = pickOrderStatus(rng.nextInt(100));
        OrderChannel channel = CHANNELS[rng.nextInt(CHANNELS.length)];
        String promoCode = rng.nextInt(100) < 35 ? PROMO_CODES.get(rng.nextInt(PROMO_CODES.size())) : null;
        Address address = rng.nextInt(100) < 85
                ? Address.newBuilder()
                        .setStreet("100 Market St")
                        .setCity("San Francisco")
                        .setState("CA")
                        .setPostalCode("94105")
                        .setCountry("US")
                        .build()
                : null;

        return Order.newBuilder()
                .setOrderId(UUID.randomUUID().toString())
                .setCustomerId(customer.getCustomerId())
                .setItems(items)
                .setStatus(status)
                .setChannel(channel)
                .setCurrency("USD")
                .setTotalAmount(total)
                .setShippingAddress(address)
                .setPromoCode(promoCode)
                .setOrderTime(orderTime.truncatedTo(ChronoUnit.MILLIS))
                .build();
    }

    /**
     * Builds a {@link PaymentEvent} corresponding to the given order, with an event time
     * randomly offset between 200 ms and 5,000 ms after {@code order.getOrderTime()}.
     *
     * @param order order associated with the payment
     * @param status payment status
     * @param amount payment amount (scaled to 2 decimal places using {@link RoundingMode#HALF_UP})
     * @param failureReason optional failure reason, or {@code null} for successful payments
     * @return generated {@link PaymentEvent} record
     */
    public static PaymentEvent paymentForOrder(Order order, PaymentStatus status, BigDecimal amount, String failureReason) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        Instant paymentTime = order.getOrderTime().plusMillis(rng.nextLong(200, 5_000));
        return PaymentEvent.newBuilder()
                .setPaymentId(UUID.randomUUID().toString())
                .setOrderId(order.getOrderId())
                .setAmount(amount.setScale(2, RoundingMode.HALF_UP))
                .setCurrency(order.getCurrency())
                .setMethod(PAYMENT_METHODS[rng.nextInt(PAYMENT_METHODS.length)])
                .setStatus(status)
                .setFailureReason(failureReason)
                .setEventTime(paymentTime.truncatedTo(ChronoUnit.MILLIS))
                .build();
    }

    private static OrderStatus pickOrderStatus(int roll) {
        if (roll < 55) return OrderStatus.CREATED;
        if (roll < 75) return OrderStatus.VALIDATED;
        if (roll < 85) return OrderStatus.PAID;
        if (roll < 92) return OrderStatus.CANCELLED;
        return OrderStatus.FAILED;
    }

    private static Customer customer(
            String id, String name, String email, CustomerTier tier, String region, Instant updatedAt) {
        return Customer.newBuilder()
                .setCustomerId(id)
                .setFullName(name)
                .setEmail(email)
                .setTier(tier)
                .setRegion(region)
                .setActive(true)
                .setUpdatedAt(updatedAt)
                .build();
    }

    private static Product product(
            String id, String sku, String name, String category, String price, boolean inStock, Instant updatedAt) {
        return Product.newBuilder()
                .setProductId(id)
                .setSku(sku)
                .setName(name)
                .setCategory(category)
                .setCurrency("USD")
                .setUnitPrice(new BigDecimal(price).setScale(2, RoundingMode.HALF_UP))
                .setInStock(inStock)
                .setUpdatedAt(updatedAt)
                .build();
    }
}
