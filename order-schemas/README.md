# order-schemas

Shared `java-library` module containing all **17 Apache Avro `.avsc` schemas** for the order processing pipeline. It compiles them into `dev.pk.order.avro.*` `SpecificRecord` classes via `avro-tools` `1.12.2` with `-string -bigDecimal`.

This module has no Spring Boot runtime, web server, or OpenTelemetry dependencies. All `order-producer` and `kstreams-*` modules depend on it via `implementation(project(":order-schemas"))`.

## Schema Catalog

Schemas are compiled in explicit dependency order: `common/` → `event/` → `derived/`.

### `src/main/avro/common/` (7 schemas)

| Schema | Type | Purpose / Symbols |
| --- | --- | --- |
| `Address` | record | Shipping address (`street`, `city`, nullable `state`, `postalCode`, `country`) |
| `CustomerTier` | enum | `STANDARD`, `SILVER`, `GOLD`, `PLATINUM` |
| `OrderChannel` | enum | `WEB`, `MOBILE`, `API`, `POS` |
| `OrderItem` | record | Line item (`productId`, `sku`, `category`, `quantity`, decimal `unitPrice(12,2)`) |
| `OrderStatus` | enum | `CREATED`, `VALIDATED`, `PAID`, `SHIPPED`, `CANCELLED`, `FAILED` |
| `PaymentMethod` | enum | `CARD`, `UPI`, `BANK_TRANSFER`, `WALLET`, `COD` |
| `PaymentStatus` | enum | `INITIATED`, `AUTHORIZED`, `CAPTURED`, `DECLINED`, `REFUNDED` |

### `src/main/avro/event/` (4 schemas)

| Schema | Topic Key | Purpose |
| --- | --- | --- |
| `Customer` | `customerId` | Compacted reference record for `KStream`–`KTable` joins |
| `Order` | `orderId` | Primary cart order event (`items[]`, `totalAmount(12,2)`, nullable `shippingAddress`/`promoCode`, `orderTime`) |
| `PaymentEvent` | `orderId` | Payment lifecycle event co-partitioned with `Order` (`amount(12,2)`, nullable `failureReason`, `eventTime`) |
| `Product` | `productId` | Compacted catalog record for `KStream`–`GlobalKTable` joins (`unitPrice(12,2)`, `inStock`) |

### `src/main/avro/derived/` (6 schemas)

| Schema | Produced By | Purpose |
| --- | --- | --- |
| `OrderLineItemEvent` | `kstreams-stateless` | Flattened line item from `Order.items` with `unitPrice(12,2)` and `lineTotal(12,2)` |
| `CustomerOrderStats` | `kstreams-aggregations` | Running per-customer stats (`orderCount`, `totalItems`, `totalSpent(16,2)`, nullable `lastOrderId`/`lastOrderTime`) |
| `WindowedOrderSummary` | `kstreams-windowing` | Window rollup (`windowType`, `windowStart`/`windowEnd`, `totalRevenue(16,2)`, `averageOrderValue(12,2)`, `isFinal`) |
| `OrderPaymentJoinResult` | `kstreams-joins` | `INNER`/`LEFT`/`OUTER` join output with nullable order and payment sides, `amountMatched`, `evaluatedAt` |
| `EnrichedOrder` | `kstreams-joins` | `Order` left-joined with `Customer` (nullable customer attributes) |
| `EnrichedOrderItem` | `kstreams-joins` | `OrderLineItemEvent` left-joined with `Product` (nullable `productName`/`inStock`) |

## Code Generation

`generateAvro` (in `build.gradle.kts`) runs `org.apache.avro.tool.Main` with:

```text
compile -string -bigDecimal schema <common/*.avsc> <event/*.avsc> <derived/*.avsc> build/generated/sources/avro/java/main
```

Because of those flags and Avro logical types:
- `string` fields generate `java.lang.String` (not `CharSequence`).
- `bytes` + `decimal` logical types generate `java.math.BigDecimal` (scale `2`, precision `12` or `16`).
- `long` + `timestamp-millis` logical types generate `java.time.Instant`.

Generated sources are added directly to the `main` source set.

## Build & Test

From the repository root:

```bash
# Generate Avro SpecificRecord Java sources only
./gradlew :order-schemas:generateAvro

# Generate, compile, and run OrderSchemaSmokeTest
./gradlew :order-schemas:check
```

> **Avro 1.12.2 security policy:** Any JVM deserializing `dev.pk.order.avro.*` requires `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` (configured in `order-schemas/build.gradle.kts` for tests and in the root `build.gradle.kts` for `avroAppModules`).

See the root [README.md](../README.md) for how the downstream modules use these schemas.
