# kstreams-stateless

Stateless Kafka Streams module (`dev.pk.kstreams.stateless`, port `8091`) using Spring Cloud Stream Kafka Streams binder and Avro schemas from `:order-schemas`.

## Key Files

- `build.gradle.kts` — Dependencies on `:order-schemas`, `spring-cloud-stream-binder-kafka-streams`, `confluent-kafka-streams-avro-serde`, and test `kafka-streams-test-utils`.
- `src/main/java/dev/pk/kstreams/stateless/StatelessApplication.java` — Minimal `@SpringBootApplication` entry point.
- `src/main/java/dev/pk/kstreams/stateless/StatelessOrderTopology.java` — Defines 3 `@Bean` functions (`filterAndTransformOrders`, `branchOrders`, `explodeLineItems`) and package-private builders (`buildFilterAndTransform`, `buildBranchOrders`, `buildExplodeLineItems`); `HIGH_VALUE_THRESHOLD = new BigDecimal("500")`.
- `src/main/resources/application.yaml` — Declares `spring.cloud.function.definition`, topic bindings, distinct per-function `application-id`s, `deserialization-exception-handler: sendToDlq`, and `dlqName: orders-dlq` on all 3 input bindings.
- `src/test/resources/application.yaml` — Sets `schema.registry.url: "mock://kstreams-stateless-test"` and disables OTLP exporters.
- `src/test/java/dev/pk/kstreams/stateless/StatelessOrderTopologyTest.java` — `TopologyTestDriver` suite using `"mock://" + getClass().getSimpleName()`.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :kstreams-stateless:test
./gradlew :kstreams-stateless:check
./gradlew :kstreams-stateless:bootRun
```

## Module Conventions & Gotchas

- **Branching API**: Never use removed `KStream#branch()`. Use `.split(Named.as("order-branch-")).branch(..., Branched.as(...)).defaultBranch(Branched.as(...))` and return an explicit array keyed by exact names (`order-branch-high-value`, `order-branch-standard`, `order-branch-cancelled-or-failed`) — `.values()` iteration order is not guaranteed.
- **Branch binding order**: `branchOrders-out-0` = `orders-high-value`, `out-1` = `orders-standard`, `out-2` = `orders-cancelled-or-failed`. Keep the returned array order aligned with `application.yaml`.
- **Distinct application IDs**: All 3 functions consume `orders`; keep distinct `spring.cloud.stream.kafka.streams.binder.functions.<fn>.application-id` entries.
- **DLQ config**: Use `deserialization-exception-handler: sendToDlq` with per-binding `consumer.dlqName: orders-dlq`.
- **Decimal rounding**: Multiply `unitPrice * quantity` with `.setScale(2, RoundingMode.HALF_UP)` for `OrderLineItemEvent.lineTotal`.
- **Downstream contract**: `order-line-items` is consumed by `kstreams-joins` (`joinOrderItemWithProduct`).
- **Avro test policy**: `mock://` tests use `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG` and rely on `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` from root `build.gradle.kts`.
