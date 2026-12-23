# order-producer

Spring Boot REST and toggleable scheduled Avro producer on port `8090`. It seeds reference topics (`customers`, `products`), publishes `orders` and `payments` events using schemas from [`order-schemas`](../order-schemas/README.md), and provides scenario endpoints for bursts, out-of-order timestamps, and DLQ poison pills.

## Topics Declared

Configured in `KafkaProducerConfig` (all with 3 partitions, replication factor 1):

| Topic Property | Default Name | Key | Value Schema | Cleanup |
| --- | --- | --- | --- | --- |
| `application.kafka.topics.orders` | `orders` | `orderId` | `Order` (or raw `String` poison pill) | delete |
| `application.kafka.topics.payments` | `payments` | `orderId` | `PaymentEvent` | delete |
| `application.kafka.topics.customers` | `customers` | `customerId` | `Customer` | `compact` |
| `application.kafka.topics.products` | `products` | `productId` | `Product` | `compact` |

Payments are keyed by `orderId` so they co-partition with `orders` for `KStream`–`KStream` joins in [`kstreams-joins`](../kstreams-joins/README.md).

## REST API (`http://localhost:8090/api`)

All endpoints return HTTP `202 Accepted`.

| Method & Path | Query / Body | Behavior |
| --- | --- | --- |
| `POST /api/scenarios/seed` | — | Publishes 6 sample `Customer` and 8 sample `Product` records from `SampleCatalog` |
| `POST /api/scenarios/random` | — | Publishes 1 random `Order` plus payment outcome (~75% `CAPTURED` matching total, ~15% `DECLINED` at 90% of total, ~10% omitted) |
| `POST /api/scenarios/burst` | `count` (default `10`, clamped `1..200`) | Publishes `count` random order/payment pairs spaced 100 ms apart |
| `POST /api/scenarios/out-of-order` | `delaySeconds` (default `10`) | Publishes a random order/payment backdated by `delaySeconds` to exercise window grace periods |
| `POST /api/scenarios/poison-pill` | `key` (`poison-1`), `payload` (`not-valid-avro`) | Sends a raw `String` to `orders` via `rawStringKafkaTemplate` to trigger DLQ handling in `kstreams-stateless` |
| `POST /api/orders` | `OrderRequest` JSON | Publishes a custom `Order` (auto-generates `orderId` and computes `totalAmount` when omitted; defaults `status=CREATED`, `channel=WEB`, `currency=USD`, `orderTime=now`) |
| `POST /api/payments` | `PaymentRequest` JSON | Publishes a custom `PaymentEvent` (auto-generates `paymentId`; defaults `currency=USD`, `method=CARD`, `status=CAPTURED`, `eventTime=now`) |

```bash
curl -X POST http://localhost:8090/api/scenarios/seed
curl -X POST http://localhost:8090/api/scenarios/random
curl -X POST "http://localhost:8090/api/scenarios/burst?count=15"
curl -X POST "http://localhost:8090/api/scenarios/out-of-order?delaySeconds=10"
curl -X POST http://localhost:8090/api/scenarios/poison-pill
```

## Configuration

Defaults in `src/main/resources/application.yaml`:

| Property / Env Var | Default | Notes |
| --- | --- | --- |
| `server.port` | `8090` | HTTP server port |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | `kafka:29092` in dev container |
| `SCHEMA_REGISTRY_URL` | `http://localhost:8082` | `http://schema-registry:8082` in dev container |
| `spring.kafka.producer.properties.auto.register.schemas` | `true` | Auto-registers Avro subjects |
| `application.producer.scheduled.enabled` | `true` | Seeds catalog on `ApplicationReadyEvent` and emits events on a fixed delay; `false` in tests |
| `application.producer.scheduled.interval-ms` | `2500` | Fixed delay between scheduled events (~15% backdated 3–12s) |

## Build, Test & Run

From the repository root:

```bash
# Run embedded Kafka integration test with mock Schema Registry (no external Kafka required)
./gradlew :order-producer:check

# Run against local/devcontainer Kafka + Schema Registry
./gradlew :order-producer:bootRun
```

See the root [README.md](../README.md) for the full pipeline and observability setup.
