# kstreams-stateless

Spring Cloud Stream Kafka Streams service on port `8091` demonstrating stateless stream processing over `Order` events (`filter`, `filterNot`, `mapValues`, `split().branch()`, `flatMapValues`) and dead-letter queue (`sendToDlq`) handling for deserialization errors.

## Topologies & Bindings

Three independent functions consume the `orders` topic, each with its own Kafka Streams `application-id`:

| Function Bean | Application ID | Input Topic | Output Topic(s) | Operations & Rules |
| --- | --- | --- | --- | --- |
| `filterAndTransformOrders` | `kstreams-stateless-filter-transform` | `orders` | `orders-valid` | `filter` (`totalAmount > 0` and non-empty `items`), `filterNot` (`CANCELLED`/`FAILED`), `mapValues` (uppercase `currency`, trim & uppercase `promoCode`) |
| `branchOrders` | `kstreams-stateless-branch` | `orders` | `orders-high-value` (`out-0`), `orders-standard` (`out-1`), `orders-cancelled-or-failed` (`out-2`) | `split().branch()` with active threshold `>= 500` (high-value), active `< 500` (standard), default branch (`CANCELLED`, `FAILED`, or unmatched) |
| `explodeLineItems` | `kstreams-stateless-explode-items` | `orders` | `order-line-items` | `flatMapValues` emitting one `OrderLineItemEvent` per `OrderItem` (preserving record key, `lineTotal` rounded `HALF_UP` scale `2`) |

> The `order-line-items` topic feeds the `KStream`–`GlobalKTable` join in [`kstreams-joins`](../kstreams-joins/README.md).

## Dead-Letter Queue (DLQ)

Deserialization failures are handled with:

```yaml
spring.cloud.stream.kafka.streams.binder.deserialization-exception-handler: sendToDlq
```

All three input bindings route malformed records (such as those emitted by `POST http://localhost:8090/api/scenarios/poison-pill` in [`order-producer`](../order-producer/README.md)) to `orders-dlq` via `consumer.dlqName: orders-dlq`.

## Configuration

Defaults in `src/main/resources/application.yaml`:

| Property / Env Var | Default | Notes |
| --- | --- | --- |
| `server.port` | `8091` | HTTP server port (Actuator only; no custom REST API) |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | `kafka:29092` in dev container |
| `SCHEMA_REGISTRY_URL` | `http://localhost:8082` | `http://schema-registry:8082` in dev container |
| `default.key.serde` | `Serdes$StringSerde` | String keys |
| `default.value.serde` | `SpecificAvroSerde` | Confluent Avro `SpecificRecord` values |

## Build, Test & Run

From the repository root:

```bash
# Run TopologyTestDriver unit tests with mock Schema Registry (no external Kafka required)
./gradlew :kstreams-stateless:check

# Run against local/devcontainer Kafka + Schema Registry
./gradlew :kstreams-stateless:bootRun
```

See the root [README.md](../README.md) for dev container setup and how to trigger sample traffic from `order-producer`.
