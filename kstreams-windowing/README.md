# kstreams-windowing

Spring Cloud Stream Kafka Streams service on port `8093` demonstrating all four Kafka Streams window types (tumbling, hopping, sliding, session) with a custom event-time `OrderEventTimestampExtractor` and an `InteractiveQueryService` REST API over `/api/windows/{type}/{key}`.

## Window Topologies, State Stores & Bindings

All four functions consume `orders` using `OrderEventTimestampExtractor` (extracts `order.getOrderTime().toEpochMilli()`, falling back to `partitionTime` if `>= 0` or `record.timestamp()`) and output `WindowedOrderSummary` records:

| Function Bean | Application ID | Grouping Key | Window & Grace | Emission | Output Topic | State Store |
| --- | --- | --- | --- | --- | --- | --- |
| `tumblingWindowOrders` | `kstreams-windowing-tumbling` | `channel` | 1m tumbling, **15s** grace | Suppressed (`isFinal=true`, `untilWindowCloses`) | `orders-window-tumbling` | `tumbling-orders-store` (`WindowStore`) |
| `hoppingWindowOrders` | `kstreams-windowing-hopping` | `channel` | 5m hopping / 1m step, **30s** grace | Live (`isFinal=false`) | `orders-window-hopping` | `hopping-orders-store` (`WindowStore`) |
| `slidingWindowOrders` | `kstreams-windowing-sliding` | `customerId` | 30s time diff, **10s** grace | Live (`isFinal=false`) | `orders-window-sliding` | `sliding-orders-store` (`WindowStore`) |
| `sessionWindowOrders` | `kstreams-windowing-session` | `customerId` | 2m inactivity gap, **15s** grace | Suppressed (`isFinal=true`, `untilWindowCloses`) | `orders-window-session` | `session-orders-store` (`SessionStore`) |

## REST Query API (`http://localhost:8093/api/windows/{type}/{key}`)

Backed by Spring Cloud Stream's `InteractiveQueryService`:

| Path | Valid `type` | `key` Meaning | Response |
| --- | --- | --- | --- |
| `GET /api/windows/tumbling/{channel}` | `tumbling` (case-insensitive) | `WEB`, `MOBILE`, `API`, `POS` | `200 OK` JSON array of `WindowSummaryResponse` (`isFinal=true`) |
| `GET /api/windows/hopping/{channel}` | `hopping` | `WEB`, `MOBILE`, `API`, `POS` | `200 OK` JSON array (`isFinal=false`) |
| `GET /api/windows/sliding/{customerId}` | `sliding` | e.g. `cust-1` | `200 OK` JSON array (`isFinal=false`) |
| `GET /api/windows/session/{customerId}` | `session` | e.g. `cust-1` | `200 OK` JSON array (`isFinal=true`) |

Unsupported `type` values return `400 Bad Request`.

```bash
curl http://localhost:8093/api/windows/tumbling/WEB
curl http://localhost:8093/api/windows/hopping/MOBILE
curl http://localhost:8093/api/windows/sliding/cust-1
curl http://localhost:8093/api/windows/session/cust-1
```

## Configuration

Defaults in `src/main/resources/application.yaml`:

| Property / Env Var | Default | Notes |
| --- | --- | --- |
| `server.port` | `8093` | HTTP server port |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | `kafka:29092` in dev container |
| `SCHEMA_REGISTRY_URL` | `http://localhost:8082` | `http://schema-registry:8082` in dev container |
| `APPLICATION_SERVER` | `localhost:8093` | Exposed as Kafka Streams `application.server` |
| `default.timestamp.extractor` | `dev.pk.kstreams.windowing.OrderEventTimestampExtractor` | Uses `Order.orderTime` for event-time windowing |
| `commit.interval.ms` | `1000` | Shorter commit interval for responsive demo updates |
| `state-store-retry` | `max-attempts: 3`, `backoff-period: 1000` | Retries during store rebalance/startup |

## Build, Test & Run

From the repository root:

```bash
# Run TopologyTestDriver unit tests with mock Schema Registry (no external Kafka required)
./gradlew :kstreams-windowing:check

# Run against local/devcontainer Kafka + Schema Registry
./gradlew :kstreams-windowing:bootRun
```

See the root [README.md](../README.md) for dev container setup and how to emit out-of-order events with `order-producer` to exercise grace periods.
