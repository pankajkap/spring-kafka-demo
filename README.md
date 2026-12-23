# Kafka Demo

Multi-module **Gradle (Kotlin DSL)** project on **Java 27**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1**, and **Apache Kafka 4.4.0** demonstrating Avro schemas, Spring Cloud Stream + Kafka Streams topologies, and OpenTelemetry observability with the Grafana LGTM stack.

## Features Demonstrated

- **Avro & Schema Registry (`order-schemas`, `order-producer`, `kstreams-*`)** — 17 `.avsc` schemas organized into `common/`, `event/`, and `derived/`, compiled in dependency order via `avro-tools` `1.12.2` (`-string -bigDecimal`), logical types (`decimal(12,2)`/`(16,2)` → `BigDecimal`, `timestamp-millis` → `Instant`), enums, nullable unions, and Confluent Schema Registry serdes (`SpecificAvroSerde`).
- **Producing & Topic Design (`order-producer`, `spring-kafka-demo`)** — REST + toggleable scheduled Avro producer with scenario endpoints for catalog seeding, random traffic, bursts, out-of-order timestamps, and raw-string poison pills; compacted reference topics (`customers`, `products`); co-partitioned event keying (`payments` keyed by `orderId`); plus a standalone `KafkaTemplate` / `@KafkaListener` demo (`spring-kafka-demo`).
- **Stateless Stream Processing (`kstreams-stateless`)** — `filter`, `filterNot`, `mapValues`, `flatMapValues` (exploding `Order.items` into `order-line-items`), and `split().branch()` routing into high-value, standard, and cancelled/failed topics.
- **Stateful Aggregations & Interactive Queries (`kstreams-aggregations`)** — `aggregate` (`CustomerOrderStats`), `count` (`orders-by-channel-count` with a per-binding `Serdes$LongSerde` override), `reduce` (`latest-customer-order`), named RocksDB `KeyValueStore`s, and `InteractiveQueryService` REST API (`/api/stats/**`).
- **Event-Time Windowing (`kstreams-windowing`)** — All four Kafka Streams window types (tumbling 1m/15s grace suppressed, hopping 5m/1m step/30s grace live, sliding 30s/10s grace live, session 2m gap/15s grace suppressed) driven by a custom `OrderEventTimestampExtractor`, grace periods, `untilWindowCloses` suppression, and `InteractiveQueryService` REST API (`/api/windows/{type}/{key}`).
- **Stream & Table Joins (`kstreams-joins`)** — `KStream`–`KStream` (inner, left, and outer joins over a 5m window with 10s grace on left/outer), `KStream`–`KTable` (left join enriching `Order` with `Customer`), and `KStream`–`GlobalKTable` (foreign-key left join enriching `OrderLineItemEvent` with `Product` without co-partitioning).
- **Error Handling & Resilience (`kstreams-stateless`, `kstreams-joins`, `kstreams-aggregations`, `kstreams-windowing`)** — Contrasts two deserialization failure strategies: `sendToDlq` routing malformed records to `orders-dlq` (`kstreams-stateless`) vs. `logAndContinue` (`kstreams-joins`), plus state-store query retries during startup/rebalance (`stateStoreRetry` / `state-store-retry`).
- **Observability & Local Tooling** — OpenTelemetry tracing, logging, and metrics exported over OTLP to Grafana LGTM, Spring Boot Actuator, Micrometer Kafka observations (`spring-kafka-demo` template & listener; `order-producer` template), and Kafbat UI pre-wired to Schema Registry.

## Best Practices Demonstrated

- **Isolated Multi-Module Build & Supply-Chain Hygiene** — Keeps `order-schemas` as a pure `java-library` (no Spring Boot, web, or OTel starters), centralizes dependency versions in [`gradle/libs.versions.toml`](gradle/libs.versions.toml), scopes the Confluent Maven repo to `io.confluent` only, pins transitive dependency overrides for published CVEs (`lz4-java`, `snappy-java`, `jackson-*`, `guava`), and enforces Avro `1.12.2` deserialization allowlisting (`-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro`).
- **Kafka 4.x & Spring Cloud Stream 5.x Idioms** — Uses `.split(Named.as(...)).branch(...).defaultBranch(...)` indexed explicitly by map key (instead of removed `KStream#branch()` or unordered `.values()`), assigns a distinct `application-id` to every function sharing an input topic, names topology operators (`Named.as(...)`) and RocksDB state stores explicitly, and uses `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG` rather than the deprecated `AbstractKafkaAvroSerDeConfig`.
- **Event Modeling & Financial Precision** — Uses log-compacted topics (`cleanup.policy=compact`) for reference tables (`customers`, `products`), keys `payments` by `orderId` to co-partition with `orders` for stream-stream joins, and enforces `BigDecimal` scale `2` with `RoundingMode.HALF_UP` across all Avro decimal calculations.
- **Fast, Broker-Free Testing** — Validates every `kstreams-*` topology with `TopologyTestDriver` and isolated `"mock://" + getClass().getSimpleName()` Schema Registry scopes, verifies producers/consumers with `@EmbeddedKafka` (`order-producer`, `spring-kafka-demo`), and round-trips Avro schemas with pure JUnit 5 (`order-schemas`) so `./gradlew check` passes with no external services.
- **Environment-Friendly Configuration** — Defaults run directly on `localhost` (`9092`, `8082`, `4318`) while env vars (`SPRING_KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`, `APPLICATION_SERVER`, OTLP endpoints) seamlessly retarget containers inside the Dev Container.

## Modules

| Module | Port | Purpose | Docs |
| --- | --- | --- | --- |
| [`spring-kafka-demo`](spring-kafka-demo/README.md) | `8080` | Basic Spring Boot Kafka Producer & Consumer (`quickstart-events`) with Embedded Kafka test | [README](spring-kafka-demo/README.md) · [AGENTS](spring-kafka-demo/AGENTS.md) |
| [`order-schemas`](order-schemas/README.md) | — | Shared `java-library` compiling 17 Avro `.avsc` schemas (`common/`, `event/`, `derived/`) via `avro-tools` `1.12.2` (`-string -bigDecimal`) into `dev.pk.order.avro.*` `SpecificRecord` classes | [README](order-schemas/README.md) · [AGENTS](order-schemas/AGENTS.md) |
| [`order-producer`](order-producer/README.md) | `8090` | REST + toggleable scheduled Avro producer (`orders`, `payments`, `customers`, `products`, bursts, out-of-order events, poison pills) | [README](order-producer/README.md) · [AGENTS](order-producer/AGENTS.md) |
| [`kstreams-stateless`](kstreams-stateless/README.md) | `8091` | `filter`/`filterNot`, `mapValues`, `flatMapValues` (`order-line-items`), `split().branch()` (`orders-high-value`, `orders-standard`, `orders-cancelled-or-failed`), and `sendToDlq` (`orders-dlq`) | [README](kstreams-stateless/README.md) · [AGENTS](kstreams-stateless/AGENTS.md) |
| [`kstreams-aggregations`](kstreams-aggregations/README.md) | `8092` | `aggregate` (`CustomerOrderStats`), `count` (`orders-by-channel-count`), `reduce` (`latest-customer-order`), named RocksDB stores, and `InteractiveQueryService` (`/api/stats/**`) | [README](kstreams-aggregations/README.md) · [AGENTS](kstreams-aggregations/AGENTS.md) |
| [`kstreams-windowing`](kstreams-windowing/README.md) | `8093` | Tumbling (1m/15s grace, suppressed), Hopping (5m/1m step/30s grace, live), Sliding (30s/10s grace, live), Session (2m gap/15s grace, suppressed), custom `OrderEventTimestampExtractor`, and `InteractiveQueryService` (`/api/windows/{type}/{key}`) | [README](kstreams-windowing/README.md) · [AGENTS](kstreams-windowing/AGENTS.md) |
| [`kstreams-joins`](kstreams-joins/README.md) | `8094` | `KStream–KStream` (`Order` ↔ `PaymentEvent` inner/left/outer), `KStream–KTable` (`Order` ↔ `Customer`), and `KStream–GlobalKTable` (`OrderLineItemEvent` ↔ `Product`) | [README](kstreams-joins/README.md) · [AGENTS](kstreams-joins/AGENTS.md) |

## End-to-End Flow

`order-producer` seeds `customers` & `products` and publishes `orders` & `payments` (plus optional poison pills). All four `kstreams-*` services consume `orders`; `kstreams-stateless` additionally emits `order-line-items`, which feeds the `Product` `GlobalKTable` join in `kstreams-joins`.

## Prerequisites & Dev Container Setup

The `.devcontainer` configuration provisions:
* **Java 27** (Eclipse Temurin) & **Gradle 9.9.4**
* **Apache Kafka 4.4.0** (KRaft mode, `kafka:29092` internal / `localhost:9092` host)
* **Confluent Schema Registry** (`confluentinc/cp-schema-registry:8.4.1-1-ubi9` — REST API on `http://localhost:8082`, with healthcheck)
* **Kafbat UI** (`ghcr.io/kafbat/kafka-ui:v1.5.1` — Web UI on `http://localhost:8081`, pre-wired to Schema Registry)
* **Grafana LGTM** (`grafana/otel-lgtm:0.44.0` — Grafana UI on `http://localhost:3000`, OTLP gRPC `4317`, OTLP HTTP `4318`)

## Build & Run

```bash
# Compile Avro schemas and run all tests across all 7 modules (no external Kafka required)
./gradlew check

# Generate Avro Java SpecificRecord classes only
./gradlew :order-schemas:generateAvro

# Run modules against local/devcontainer Kafka + Schema Registry
./gradlew :spring-kafka-demo:bootRun
./gradlew :order-producer:bootRun
./gradlew :kstreams-stateless:bootRun
./gradlew :kstreams-aggregations:bootRun
./gradlew :kstreams-windowing:bootRun
./gradlew :kstreams-joins:bootRun
```

### Producer & Query Endpoints

```bash
# Seed customers & products, emit bursts, out-of-order events, or a DLQ poison pill
curl -X POST http://localhost:8090/api/scenarios/seed
curl -X POST "http://localhost:8090/api/scenarios/burst?count=15"
curl -X POST "http://localhost:8090/api/scenarios/out-of-order?delaySeconds=10"
curl -X POST http://localhost:8090/api/scenarios/poison-pill

# Inspect live Kafka Streams state stores
curl http://localhost:8092/api/stats/customers
curl http://localhost:8092/api/stats/channels
curl http://localhost:8093/api/windows/tumbling/WEB
curl http://localhost:8093/api/windows/session/cust-1
```

Inside the Dev Container, `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `SCHEMA_REGISTRY_URL`, and OTLP endpoints are wired to `kafka:29092`, `http://schema-registry:8082`, and `http://lgtm:4318`. On the host, defaults point to `localhost:9092`, `http://localhost:8082`, and `http://localhost:4318`.

> **Avro 1.12.2 note:** Any JVM deserializing `dev.pk.order.avro.*` requires `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` (already configured in `build.gradle.kts` for `Test` and `JavaExec`/`bootRun`).

## Reference Documentation

* [Spring Boot Reference](https://docs.spring.io/spring-boot/4.2/index.html)
* [Spring Cloud Stream Kafka Streams Binder](https://docs.spring.io/spring-cloud-stream/reference/kafka/kafka-streams-binder/index.html)
* [Apache Avro Documentation](https://avro.apache.org/docs/1.12.2/)
* [Confluent Schema Registry](https://docs.confluent.io/platform/current/schema-registry/index.html)
