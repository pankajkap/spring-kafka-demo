# kstreams-joins

Kafka Streams joins module (`dev.pk.kstreams.joins`, port `8094`) covering `KStream`–`KStream` (inner/left/outer), `KStream`–`KTable`, and `KStream`–`GlobalKTable` joins over Avro records from `:order-schemas`.

## Key Files

- `build.gradle.kts` — Dependencies on `:order-schemas`, `spring-cloud-stream-binder-kafka-streams`, `confluent-kafka-streams-avro-serde`, and test `kafka-streams-test-utils`.
- `src/main/java/dev/pk/kstreams/joins/JoinsApplication.java` — Minimal `@SpringBootApplication` entry point.
- `src/main/java/dev/pk/kstreams/joins/OrderJoinsTopology.java` — Defines 5 `@Bean` `BiFunction`s (`innerJoinOrderPayment`, `leftJoinOrderPayment`, `outerJoinOrderPayment`, `joinOrderWithCustomer`, `joinOrderItemWithProduct`), `JOIN_WINDOW = 5m`, `JOIN_GRACE = 10s`, and join-type constants (`INNER`, `LEFT`, `OUTER`).
- `src/main/resources/application.yaml` — Bindings, distinct per-function `application-id`s, `deserialization-exception-handler: logAndContinue`, `commit.interval.ms: 1000`.
- `src/test/resources/application.yaml` — Sets `schema.registry.url: "mock://kstreams-joins-test"`, tracing probability `0.0`, and disables OTLP exporters.
- `src/test/java/dev/pk/kstreams/joins/OrderJoinsTopologyTest.java` — `TopologyTestDriver` suite covering all 5 join functions, missing-side/orphan handling, and coexistence without store-name collisions.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :kstreams-joins:test
./gradlew :kstreams-joins:check
./gradlew :kstreams-joins:bootRun
```

## Module Conventions & Gotchas

- **Explicit join names & store names**: Inner, left, and outer joins use distinct `StreamJoined#withName(...)` and `#withStoreName(...)` values (`order-payment-{inner,left,outer}-join-store`) so they can coexist in a single topology without collisions (tested explicitly by `allThreeOrderPaymentJoinsCoexistWithoutStoreNameCollisions`).
- **Grace period difference**: `innerJoinOrderPayment` uses `JoinWindows.ofTimeDifferenceWithNoGrace(5m)`; `leftJoinOrderPayment` and `outerJoinOrderPayment` use `JoinWindows.ofTimeDifferenceAndGrace(5m, 10s)` so unmatched/orphan records emit after window + grace closes.
- **Co-partitioning & keys**:
  - `Order` and `PaymentEvent` are both keyed by `orderId` (guaranteed by `order-producer`).
  - `joinOrderWithCustomer` explicitly re-keys `orders` via `.selectKey((orderId, order) -> order.getCustomerId(), Named.as("rekey-order-by-customer"))` before joining the `Customer` `KTable` (triggers repartitioning).
  - `joinOrderItemWithProduct` uses `GlobalKTable` with foreign-key mapper `(orderKey, item) -> item.getProductId()` — no re-keying or co-partitioning required, output stays keyed by `orderId`.
- **Distinct application IDs**: All 5 functions have unique `spring.cloud.stream.kafka.streams.binder.functions.<fn>.application-id` entries (required since the first 4 share `orders`).
- **Deserialization handler**: Uses `logAndContinue` (unlike `kstreams-stateless` which uses `sendToDlq`).
- **Cross-module dependency**: `joinOrderItemWithProduct` reads `order-line-items`, which is produced by `kstreams-stateless` (not `order-producer`).
- **Amount comparison**: Uses `BigDecimal#compareTo` (not `equals`) for `amountMatched` so scale differences do not cause false mismatches.
- **Avro test policy**: Uses `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG` with `mock://OrderJoinsTopologyTest` and relies on `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` from root `build.gradle.kts`.
