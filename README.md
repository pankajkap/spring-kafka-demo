# Kafka Demo

Multi-module **Gradle (Kotlin DSL)** project on **Java 27** and **Spring Boot 4.2.0** demonstrating Apache Kafka integrations and OpenTelemetry observability with the Grafana LGTM stack.

## Modules

* [`spring-kafka-demo`](spring-kafka-demo): Spring Boot Kafka Producer & Consumer with scheduled message production, Micrometer observation, OpenTelemetry OTLP export, and Embedded Kafka test coverage.

## Prerequisites & Dev Container Setup

The repository includes a `.devcontainer` configuration provisioning:
* **Java 27** (Eclipse Temurin) & **Gradle 9.9.4**
* **Apache Kafka 4.4.0** (KRaft mode, `kafka:29092` internal / `localhost:9092` host)
* **Confluent Schema Registry** (`confluentinc/cp-schema-registry:7.9.0` — REST API on `http://localhost:8082`)
* **Kafbat UI** (`ghcr.io/kafbat/kafka-ui:v1.5.1` — Web UI on `http://localhost:8081` for topics, consumer groups, and message traffic)
* **Grafana LGTM** (`grafana/otel-lgtm:0.42.0` — Grafana UI on `http://localhost:3000`, OTLP gRPC `4317`, OTLP HTTP `4318`)

### Platform Notes
* **Windows 11 + WSL2 (Ubuntu 26) + Docker Desktop**: Clone the repository inside the WSL2 Linux filesystem (e.g. `~/projects/...`), **not** under `/mnt/c/...`, and open it from WSL2 so bind mounts and file watching run at native Linux speed.
* **Ubuntu 26 + Docker**: Open directly in VS Code Dev Containers or IntelliJ IDEA Dev Containers; `updateRemoteUserUID` aligns the container `vscode` user UID with your host user.

## Build & Run

```bash
# Run tests across all modules
./gradlew check

# Run the spring-kafka-demo application
./gradlew :spring-kafka-demo:bootRun
```

Inside the Dev Container, `SPRING_KAFKA_BOOTSTRAP_SERVERS` and the Spring Boot OTLP endpoints are automatically wired to `kafka:29092` and `http://lgtm:4318`. When running directly on the host against the Compose services, defaults point to `localhost:9092` and `http://localhost:4318`.

## Reference Documentation

* [Spring Boot Reference](https://docs.spring.io/spring-boot/4.2/index.html)
* [Spring for Apache Kafka](https://docs.spring.io/spring-kafka/reference/index.html)
