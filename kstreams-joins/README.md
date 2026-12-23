# kstreams-joins

Spring Cloud Stream Kafka Streams service on port `8094` demonstrating all three Kafka Streams join families: `KStream`–`KStream` (inner, left, outer), `KStream`–`KTable`, and `KStream`–`GlobalKTable`.

## Topologies & Bindings

Five independent `BiFunction` topologies run under distinct Kafka Streams `application-id`s:

| Function Bean | Application ID | Pattern | Inputs (`in-0` / `in-1`) | Output Topic | Join Details |
| --- | --- | --- | --- | --- | --- |
| `innerJoinOrderPayment` | `kstreams-joins-inner` | `KStream`–`KStream` inner | `orders` / `payments` | `order-payment-join-inner` | 5m symmetric window, **no grace**; emits matched `OrderPaymentJoinResult` with `amountMatched` |
| `leftJoinOrderPayment` | `kstreams-joins-left` | `KStream`–`KStream` left | `orders` / `payments` | `order-payment-join-left` | 5m window, **10s grace**; unmatched orders emit with `null` payment fields |
| `outerJoinOrderPayment` | `kstreams-joins-outer` | `KStream`–`KStream` outer | `orders` / `payments` | `order-payment-join-outer` | 5m window, **10s grace**; unmatched orders or orphan payments emit with `null` opposite side |
| `joinOrderWithCustomer` | `kstreams-joins-customer` | `KStream`–`KTable` left | `orders` / `customers` | `enriched-orders` | Re-keys `Order` by `customerId`; left-joins `Customer` table into `EnrichedOrder` |
| `joinOrderItemWithProduct` | `kstreams-joins-product` | `KStream`–`GlobalKTable` left | `order-line-items` / `products` | `enriched-order-items` | Foreign-key lookup via `item.getProductId()` (no co-partitioning required) into `EnrichedOrderItem` |

> `joinOrderItemWithProduct` consumes `order-line-items`, which is produced by [`kstreams-stateless`](../kstreams-stateless/README.md). `orders`, `payments`, `customers`, and `products` are produced by [`order-producer`](../order-producer/README.md).

## Configuration

Defaults in `src/main/resources/application.yaml`:

| Property / Env Var | Default | Notes |
| --- | --- | --- |
| `server.port` | `8094` | HTTP server port (Actuator only; no custom REST API) |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | `kafka:29092` in dev container |
| `SCHEMA_REGISTRY_URL` | `http://localhost:8082` | `http://schema-registry:8082` in dev container |
| `deserialization-exception-handler` | `logAndContinue` | Logs and skips poison-pill records instead of halting or sending to DLQ |
| `commit.interval.ms` | `1000` | Shorter commit interval for demo responsiveness |
| `default.key.serde` | `Serdes$StringSerde` | String keys |
| `default.value.serde` | `SpecificAvroSerde` | Confluent Avro `SpecificRecord` values |

## Build, Test & Run

From the repository root:

```bash
# Run TopologyTestDriver unit tests with mock Schema Registry (no external Kafka required)
./gradlew :kstreams-joins:check

# Run against local/devcontainer Kafka + Schema Registry
./gradlew :kstreams-joins:bootRun
```

See the root [README.md](../README.md) for dev container setup and full end-to-end startup order (`order-producer` + `kstreams-stateless` + `kstreams-joins`).
