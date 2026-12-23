# kstreams-windowing

Windowed Kafka Streams module (`dev.pk.kstreams.windowing`, port `8093`) demonstrating tumbling, hopping, sliding, and session windows with event-time extraction and interactive queries.

## Key Files

- `build.gradle.kts` — Dependencies on `:order-schemas`, `spring-cloud-stream-binder-kafka-streams`, `confluent-kafka-streams-avro-serde`, and test `kafka-streams-test-utils`.
- `src/main/java/dev/pk/kstreams/windowing/WindowingApplication.java` — Minimal `@SpringBootApplication` entry point.
- `src/main/java/dev/pk/kstreams/windowing/OrderEventTimestampExtractor.java` — `TimestampExtractor` returning `order.getOrderTime().toEpochMilli()` when present, else `partitionTime` (if `>= 0`) or `record.timestamp()`.
- `src/main/java/dev/pk/kstreams/windowing/WindowingOrderTopology.java` — Defines 4 `@Bean` functions (`tumblingWindowOrders`, `hoppingWindowOrders`, `slidingWindowOrders`, `sessionWindowOrders`), public `build*WindowStream` methods, store constants (`TUMBLING_STORE`, `HOPPING_STORE`, `SLIDING_STORE`, `SESSION_STORE`), window type constants, and `computeAverage(...)`.
- `src/main/java/dev/pk/kstreams/windowing/WindowQueryController.java` — `GET /api/windows/{type}/{key}` querying `ReadOnlyWindowStore` (tumbling/hopping/sliding) or `ReadOnlySessionStore` (session) via `InteractiveQueryService`, returning `WindowSummaryResponse` DTOs.
- `src/main/resources/application.yaml` — Bindings, distinct per-function `application-id`s, `default.timestamp.extractor`, `application.server`, `commit.interval.ms: 1000`, and `state-store-retry`.
- `src/test/resources/application.yaml` — Sets `schema.registry.url: mock://kstreams-windowing-test` and disables OTLP exporters.
- `src/test/java/dev/pk/kstreams/windowing/WindowingOrderTopologyTest.java` — `TopologyTestDriver` tests covering suppression, grace periods, overlapping hopping windows, sliding window grouping, and session merging.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :kstreams-windowing:test
./gradlew :kstreams-windowing:check
./gradlew :kstreams-windowing:bootRun
```

## Module Conventions & Gotchas

- **Window specs** (do not drift from code/tests):
  - Tumbling: `1m` size, `15s` grace, `Suppressed.untilWindowCloses(unbounded())` (`isFinal=true`), keyed by `channel`.
  - Hopping: `5m` size, `1m` advance, **`30s` grace**, live (`isFinal=false`), keyed by `channel`.
  - Sliding: `30s` time difference, `10s` grace, live (`isFinal=false`), keyed by `customerId`.
  - Session: `2m` inactivity gap, `15s` grace, `Suppressed.untilWindowCloses(unbounded())` (`isFinal=true`), keyed by `customerId`, requires session `merger` (`mergeSummaries`).
- **Suppression behavior**: Tumbling and session outputs stay silent until stream time advances past `windowEnd + grace` (via a newer record on the partition). State store queries via `WindowQueryController` still reflect in-progress state in the underlying RocksDB store.
- **Distinct application IDs**: All 4 functions consume `orders`; keep distinct `spring.cloud.stream.kafka.streams.binder.functions.<fn>.application-id` entries.
- **Decimal rounding**: `computeAverage` and `scaleAmount` always use scale `2` with `RoundingMode.HALF_UP`.
- **Session vs Window store**: `session` uses `QueryableStoreTypes.sessionStore()` and `ReadOnlySessionStore#fetch(key)`; the other 3 use `QueryableStoreTypes.windowStore()` and `ReadOnlyWindowStore#fetch(key, key, Instant.EPOCH, MAX_WINDOW_TIME)`. Always close returned iterators with try-with-resources.
- **Local-only interactive queries**: No remote-host HTTP forwarding is implemented for multi-instance deployments.
- **Serde config**: `WindowingOrderTopology` uses `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG`; note that `WindowingOrderTopologyTest` currently passes `"schema.registry.url"` literal in `Properties` (prefer the constant if editing).
- **Config key casing**: This module uses kebab-case `state-store-retry` (`max-attempts`, `backoff-period`); `deserialization-exception-handler` is not overridden here.
- **Avro test policy**: Relies on `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` from root `build.gradle.kts`.
