# spring-kafka-demo

Legacy Spring Boot Kafka producer/consumer demo on port `8080` (Spring Boot default). It sends and consumes plain `String` key-value records on the `quickstart-events` topic and does **not** depend on `order-schemas` or Confluent Schema Registry.

## What It Demonstrates

| Component | Role |
| --- | --- |
| `dev.pk.demo.Application` | Spring Boot entry point with `@EnableScheduling` |
| `dev.pk.demo.service.KafkaProducer` | Wraps `KafkaTemplate<String, String>` to send records and log outcomes |
| `dev.pk.demo.service.KafkaConsumer` | `@KafkaListener` on `${application.kafka.topic.name}` retaining `lastConsumerRecord` |
| `dev.pk.demo.service.ScheduledProducer` | Emits `keyN` / `value(N+1)` every 1s (`fixedDelay = 1L`, `TimeUnit.SECONDS`) when enabled |

## Configuration

Main defaults in `src/main/resources/application.yaml`:

| Property | Default | Notes |
| --- | --- | --- |
| `spring.kafka.bootstrap-servers` | `localhost:9092` | Overridable via `SPRING_KAFKA_BOOTSTRAP_SERVERS` |
| `spring.kafka.consumer.group-id` | `demo-consumer-group` | Consumer group for `@KafkaListener` |
| `spring.kafka.template.observation-enabled` | `true` | Micrometer/OTel observation on sends |
| `spring.kafka.listener.observation-enabled` | `true` | Micrometer/OTel observation on listens |
| `application.kafka.topic.name` | `quickstart-events` | Producer and consumer topic |
| `application.kafka.scheduled-producer.enabled` | `true` | `false` in `src/test/resources/application.yaml` |
| `management.opentelemetry.*.export.otlp.endpoint` | `http://localhost:4318/v1/{traces,logs}` | Overridden to `lgtm:4318` in dev container |
| `management.otlp.metrics.export.url` | `http://localhost:4318/v1/metrics` | Overridden to `lgtm:4318` in dev container |

## Build, Test & Run

From the repository root:

```bash
# Compile and run the embedded Kafka test (no external Kafka required)
./gradlew :spring-kafka-demo:check

# Run against local/devcontainer Kafka
./gradlew :spring-kafka-demo:bootRun
```

See the root [README.md](../README.md) for dev container setup and observability stack details.
