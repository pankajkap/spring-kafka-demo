# Kafka Demo

Multi-module **Gradle (Kotlin DSL)** project on **Java 27**, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1**, and **Apache Kafka 4.4.0** demonstrating Avro schemas, Spring Cloud Stream + Kafka Streams topologies, and OpenTelemetry observability with the Grafana LGTM stack.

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
* **Grafana LGTM** (`grafana/otel-lgtm:0.42.0` — Grafana UI on `http://localhost:3000`, OTLP gRPC `4317`, OTLP HTTP `4318`)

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
