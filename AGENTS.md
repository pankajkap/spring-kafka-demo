# kafka-demo

Multi-module Gradle (Kotlin DSL) project demonstrating Apache Kafka, Avro schemas, Spring Cloud Stream + Kafka Streams, and OpenTelemetry.

- **Modules** (`settings.gradle.kts` — each has its own `README.md` and `AGENTS.md` with module-specific details):
  - [`spring-kafka-demo`](spring-kafka-demo/AGENTS.md) (port `8080`) — Legacy Spring Boot Kafka producer/consumer app (`dev.pk.demo.Application`, topic `quickstart-events`). Does not depend on `order-schemas`.
  - [`order-schemas`](order-schemas/AGENTS.md) — Shared `java-library` module compiling 17 Avro `.avsc` files under `src/main/avro/{common,event,derived}` into `dev.pk.order.avro.*` `SpecificRecord` classes via `generateAvro` (`avro-tools` 1.12.2 with `-string -bigDecimal`).
  - [`order-producer`](order-producer/AGENTS.md) (port `8090`) — REST + toggleable scheduled Avro producer seeding `customers` & `products` and publishing `orders`, `payments`, out-of-order events, bursts, and poison-pill messages (`orders-dlq`).
  - [`kstreams-stateless`](kstreams-stateless/AGENTS.md) (port `8091`) — Spring Cloud Stream Kafka Streams: `filter`/`filterNot`, `mapValues`, `flatMapValues` (`order-line-items`), `split().branch()` (explicit map-key array ordering), and `deserialization-exception-handler: sendToDlq` (`orders-dlq`).
  - [`kstreams-aggregations`](kstreams-aggregations/AGENTS.md) (port `8092`) — `aggregate` (`CustomerOrderStats`), `count` (`orders-by-channel-count`), `reduce` (`latest-customer-order`), named RocksDB stores, and `InteractiveQueryService` REST API (`/api/stats/**`).
  - [`kstreams-windowing`](kstreams-windowing/AGENTS.md) (port `8093`) — All 4 window types: tumbling (1m/15s grace, suppressed), hopping (5m/1m step/30s grace, live), sliding (30s/10s grace, live), session (2m gap/15s grace, suppressed), custom `OrderEventTimestampExtractor`, and `InteractiveQueryService` REST API (`/api/windows/{type}/{key}`).
  - [`kstreams-joins`](kstreams-joins/AGENTS.md) (port `8094`) — `KStream–KStream` (`Order` ↔ `PaymentEvent` inner/left/outer, 5m window, 10s grace on left/outer), `KStream–KTable` (`Order` ↔ `Customer`), `KStream–GlobalKTable` (`OrderLineItemEvent` ↔ `Product`), and `deserialization-exception-handler: logAndContinue`.
- **Cross-module topic flow**: `order-producer` owns `orders`, `payments`, `customers`, `products`. `kstreams-stateless` produces `order-line-items`, which `kstreams-joins` (`joinOrderItemWithProduct`) consumes.
- **Stack**: **Java 27** (Eclipse Temurin), **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1** (Spring Cloud Stream `5.1.1`), **Gradle 9.9.4** (wrapper `./gradlew`), **Avro 1.12.2**, **Confluent 8.4.1** (Schema Registry + serdes), **Apache Kafka 4.4.0**.
- **Root build isolation**: `build.gradle.kts` puts `order-schemas` in `libraryModules` (no Boot/web/OTel starters), imports `spring-cloud-dependencies` BOM for app modules, sets `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` on `Test`/`JavaExec` for `avroAppModules`, and scopes the Confluent Maven repo to `io.confluent`.
- **Versions catalog**: `gradle/libs.versions.toml`

## Commands

Use the Gradle wrapper; never `gradle` directly.

```bash
# Everything: compile + test across all 7 modules
./gradlew check

# Generate Avro Java classes only
./gradlew :order-schemas:generateAvro

# Run one module (needs Kafka + Schema Registry for order-producer / kstreams-*)
./gradlew :order-producer:bootRun
./gradlew :kstreams-stateless:bootRun
./gradlew :kstreams-aggregations:bootRun
./gradlew :kstreams-windowing:bootRun
./gradlew :kstreams-joins:bootRun
```

There is no separate lint, format, or typecheck step — `check` covers build + test.

## Tests

- `order-schemas`: `OrderSchemaSmokeTest` (pure JUnit 5) validates Avro round-trips with `String`, `BigDecimal`, `Instant`, and nullable unions.
- `order-producer`: `OrderProducerEmbeddedKafkaTest` (`@EmbeddedKafka` + `mock://order-producer-test`).
- `spring-kafka-demo`: `ProducerConsumerWithEmbeddedKafkaTest` (`@EmbeddedKafka`).
- `kstreams-*`: `TopologyTestDriver` suites using unique `"mock://" + getClass().getSimpleName()` Schema Registry scopes (no external Kafka/Schema Registry needed).
- **Avro 1.12.2 security policy**: Any JVM deserializing `dev.pk.order.avro.*` must set `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` (configured in `build.gradle.kts` for `avroAppModules` and in `order-schemas/build.gradle.kts` for tests).

## Kafka 4.x / Spring Cloud Stream 5.x conventions

- Never use removed `KStream#branch()`; use `.split(Named.as(...)).branch(...).defaultBranch(...)` and index the returned `Map` explicitly (its `.values()` order is not guaranteed).
- DLQ binder value is `sendToDlq` with per-binding `consumer.dlqName` (`kstreams-stateless`); `kstreams-joins` uses `logAndContinue`.
- Use distinct `spring.cloud.stream.kafka.streams.binder.functions.<fn>.application-id` values whenever multiple functions in one module consume the same input topic.
- Use `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG` (not deprecated `AbstractKafkaAvroSerDeConfig`).
- Always pass `RoundingMode.HALF_UP` with scale `2` for `BigDecimal` divisions/calculations feeding Avro decimal fields.
- Keep module `README.md` and `AGENTS.md` updated whenever a module's topics, bindings, stores, endpoints, or configuration change.

## Running / dev container

- Defaults: Kafka `localhost:9092`, Schema Registry `http://localhost:8082`, OTLP `http://localhost:4318`.
- `.devcontainer/compose.yaml`: Kafka `4.4.0` KRaft, Schema Registry `8.4.1-1-ubi9` (with healthcheck), Kafbat UI (`8081`, wired to Schema Registry), Grafana LGTM (`3000`/`4317`/`4318`). Env vars override to `kafka:29092`, `http://schema-registry:8082`, `lgtm:4318`.
- `SCHEMA_REGISTRY_URL` is a custom env var referenced explicitly via `${SCHEMA_REGISTRY_URL:http://localhost:8082}`.

## Notable gaps (do not invent)

- No CI workflows (no `.github`), no pre-commit config, no formatter/lint/typecheck plugins.
- `bootRun` requires Kafka (and Schema Registry for Avro modules); tests do not.
