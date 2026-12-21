# kafka-demo

Single-module Gradle (Kotlin DSL) Spring Boot app demonstrating Kafka + OpenTelemetry.

- **Module**: `spring-kafka-demo` (only module listed in `settings.gradle.kts`)
- **Entrypoint**: `dev.pk.demo.Application` (`spring-kafka-demo/src/main/java/dev/pk/demo/Application.java`)
- **Services**: `dev.pk.demo.service.{KafkaProducer, KafkaConsumer, ScheduledProducer}`
- **Java 27** (Eclipse Temurin), **Spring Boot 4.2.0**, **Gradle 9.9.4** (wrapper `./gradlew`)
- **Versions catalog**: `gradle/libs.versions.toml`

## Commands

Use the Gradle wrapper; never `gradle` directly.

```bash
# Everything: compile + test (the only verification step configured)
./gradlew check

# One module
./gradlew :spring-kafka-demo:<task>

# One test class (JUnit 5; Embedded Kafka, no external broker needed)
./gradlew :spring-kafka-demo:test --tests "dev.pk.demo.service.ProducerConsumerWithEmbeddedKafkaTest"

# Run the app (needs Kafka reachable; defaults to localhost:9092)
./gradlew :spring-kafka-demo:bootRun
```

There is no separate lint, format, or typecheck step — `check` covers build + test.

## Tests

- One test class: `ProducerConsumerWithEmbeddedKafkaTest`. It launches **Embedded Kafka** (`spring-boot-starter-kafka-test`) and auto-creates topic `quickstart-events`, so tests run with no external Kafka.
- `@DirtiesContext` + `TimeUnit.SECONDS.sleep(1)`; expect ~20–30s per run.
- `src/test/resources/application.yaml` disables the scheduled producer and OTLP export; `src/main/resources/application.yaml` enables scheduled production and OTLP to `localhost:4318`.

## Running the app / dev container

- `application.yaml` defaults: Kafka `localhost:9092`, topic `quickstart-events`, OTLP `http://localhost:4318`.
- Inside `.devcontainer` (compose: Kafka 4.4.0 KRaft, Schema Registry, LGTM, Kafbat UI), env vars override to `kafka:29092` and `lgtm:4318` (`SPRING_KAFKA_BOOTSTRAP_SERVERS`, `MANAGEMENT_*_OTLP_*`).
- Schema Registry runs at `schema-registry:8082` internally / `localhost:8082` on the host.
- `bootRun` against host defaults will emit producer errors if no Kafka broker is running on `localhost:9092`.

## Notable gaps (do not invent)

- No CI workflows (no `.github`), no pre-commit config, no formatter/lint/typecheck plugins, no codegen.
- No `AGENTS.md`, `CLAUDE.md`, `.cursor/rules`, or `opencode.json` existed before this file.
- `bootRun` requires Kafka; tests do not (Embedded Kafka).
