# kstreams-aggregations

Stateful Kafka Streams aggregation module (`dev.pk.kstreams.aggregations`, port `8092`) with named RocksDB `KeyValueStore`s and interactive query REST endpoints.

## Key Files

- `build.gradle.kts` — Dependencies on `:order-schemas`, `spring-cloud-stream-binder-kafka-streams`, `confluent-kafka-streams-avro-serde`, and test `kafka-streams-test-utils`.
- `src/main/java/dev/pk/kstreams/aggregations/AggregationsApplication.java` — Minimal `@SpringBootApplication` entry point.
- `src/main/java/dev/pk/kstreams/aggregations/OrderAggregationTopology.java` — Defines 3 `@Bean` functions (`aggregateCustomerOrders`, `countOrdersByChannel`, `latestOrderByCustomer`), public store name constants (`CUSTOMER_ORDER_STATS_STORE`, `ORDERS_BY_CHANNEL_COUNT_STORE`, `LATEST_CUSTOMER_ORDER_STORE`), and `createAvroSerde(String)`.
- `src/main/java/dev/pk/kstreams/aggregations/AggregationQueryController.java` — REST endpoints under `/api/stats` querying the 3 local `ReadOnlyKeyValueStore`s via `InteractiveQueryService`, returning `CustomerStatsResponse` / `LatestOrderResponse` DTOs (never raw Avro `SpecificRecord`s).
- `src/main/resources/application.yaml` — Bindings, distinct per-function `application-id`s, `application.server`, `stateStoreRetry`, and `LongSerde` override for `countOrdersByChannel-out-0`.
- `src/test/resources/application.yaml` — Sets `schema.registry.url: "mock://kstreams-aggregations-test"` and disables OTLP exporters.
- `src/test/java/dev/pk/kstreams/aggregations/OrderAggregationTopologyTest.java` — `TopologyTestDriver` suite verifying both output topics and materialized state stores.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :kstreams-aggregations:test
./gradlew :kstreams-aggregations:check
./gradlew :kstreams-aggregations:bootRun
```

## Module Conventions & Gotchas

- **Distinct application IDs**: All 3 functions consume `orders`; keep distinct `spring.cloud.stream.kafka.streams.binder.functions.<fn>.application-id` entries.
- **Explicit value serde override**: `countOrdersByChannel-out-0` must keep `producer.valueSerde: org.apache.kafka.common.serialization.Serdes$LongSerde` because the binder default is `SpecificAvroSerde`.
- **Store names are public constants**: Reference `OrderAggregationTopology.*_STORE` constants in both topology and controller/tests to prevent typos.
- **Always close `KeyValueIterator`**: Use try-with-resources when calling `store.all()` in `AggregationQueryController`.
- **Local-only interactive queries**: `AggregationQueryController` queries local stores via `interactiveQueryService.getQueryableStore(...)` with no remote-host HTTP forwarding for multi-instance deployments.
- **Filtering asymmetry**: Only `aggregateCustomerOrders` excludes `CANCELLED`/`FAILED` (and `null`) orders; `countOrdersByChannel` and `latestOrderByCustomer` process all statuses.
- **Event-time tie-breaking**: `latestOrderByCustomer` and `lastOrderId`/`lastOrderTime`/`currency` in `CustomerOrderStats` update when `!orderTime.isBefore(existingTime)` (ties favor incoming).
- **Decimal rounding**: Keep `BigDecimal` totals scaled to `2` with `RoundingMode.HALF_UP`.
- **Serde config**: Use `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG`; tests read `"mock://" + getClass().getSimpleName()` and rely on `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` from root `build.gradle.kts`.
- **Config key casing**: This module uses camelCase `stateStoreRetry` (`maxAttempts`, `backOffInterval`); `deserialization-exception-handler` is not overridden here.
