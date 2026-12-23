# kstreams-aggregations

Spring Cloud Stream Kafka Streams service on port `8092` demonstrating stateful aggregations (`aggregate`, `count`, `reduce`), named RocksDB state stores, and an `InteractiveQueryService` REST API over `/api/stats/**`.

## Topologies, State Stores & Bindings

Three independent functions consume the `orders` topic, each with its own Kafka Streams `application-id`:

| Function Bean | Application ID | Output Topic | State Store (KeyValueStore) | Behavior |
| --- | --- | --- | --- | --- |
| `aggregateCustomerOrders` | `kstreams-aggregations-customer-stats` | `customer-order-stats` | `customer-order-stats-store` | Filters out `null`, `CANCELLED`, and `FAILED` orders; re-keys by `customerId`; accumulates `CustomerOrderStats` (`orderCount`, `totalItems`, `totalSpent`, `currency`, `lastOrderId`, `lastOrderTime`) |
| `countOrdersByChannel` | `kstreams-aggregations-channel-count` | `orders-by-channel-count` | `orders-by-channel-count-store` | Groups by `order.getChannel().name()`; emits running `Long` counts (`producer.valueSerde: Serdes$LongSerde`) |
| `latestOrderByCustomer` | `kstreams-aggregations-latest-order` | `latest-customer-order` | `latest-customer-order-store` | Re-keys by `customerId`; `reduce` retains the `Order` with the latest `orderTime` (ties favor incoming order) |

> `latestOrderByCustomer` and `countOrdersByChannel` include **all** order statuses, whereas `aggregateCustomerOrders` skips `CANCELLED` and `FAILED` orders.

## REST Query API (`http://localhost:8092/api/stats`)

Backed by Spring Cloud Stream's `InteractiveQueryService`:

| Method & Path | Response |
| --- | --- |
| `GET /api/stats/customers` | JSON array of `CustomerStatsResponse` for all customers in `customer-order-stats-store` |
| `GET /api/stats/customers/{customerId}` | `CustomerStatsResponse` for one customer, or `404 Not Found` |
| `GET /api/stats/channels` | Sorted JSON map (`TreeMap`) of channel name → order count |
| `GET /api/stats/customers/{customerId}/latest-order` | `LatestOrderResponse` summary of the latest `Order`, or `404 Not Found` |

```bash
curl http://localhost:8092/api/stats/customers
curl http://localhost:8092/api/stats/customers/cust-1
curl http://localhost:8092/api/stats/channels
curl http://localhost:8092/api/stats/customers/cust-1/latest-order
```

## Configuration

Defaults in `src/main/resources/application.yaml`:

| Property / Env Var | Default | Notes |
| --- | --- | --- |
| `server.port` | `8092` | HTTP server port |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | `kafka:29092` in dev container |
| `SCHEMA_REGISTRY_URL` | `http://localhost:8082` | `http://schema-registry:8082` in dev container |
| `APPLICATION_SERVER` | `localhost:8092` | Exposed as Kafka Streams `application.server` |
| `stateStoreRetry` | `maxAttempts: 5`, `backOffInterval: 2000` | Retries during store rebalance/startup |
| `countOrdersByChannel-out-0.producer.valueSerde` | `Serdes$LongSerde` | Overrides default `SpecificAvroSerde` |

## Build, Test & Run

From the repository root:

```bash
# Run TopologyTestDriver unit tests with mock Schema Registry (no external Kafka required)
./gradlew :kstreams-aggregations:check

# Run against local/devcontainer Kafka + Schema Registry
./gradlew :kstreams-aggregations:bootRun
```

See the root [README.md](../README.md) for dev container setup and sample producer commands.
