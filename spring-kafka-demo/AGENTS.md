# spring-kafka-demo

Standalone Spring Boot Kafka producer/consumer module (`dev.pk.demo`). Isolated from the Avro / Kafka Streams modules — does **not** depend on `:order-schemas` or Confluent Schema Registry.

## Key Files

- `build.gradle.kts` — Only adds `spring-boot-starter-kafka` and `spring-boot-starter-kafka-test` (root build supplies Boot, webmvc, actuator, OTel, devtools, and test starters).
- `src/main/java/dev/pk/demo/Application.java` — `@SpringBootApplication` + `@EnableScheduling`.
- `src/main/java/dev/pk/demo/service/KafkaProducer.java` — Package-private `send(String topicName, String key, String value)` using `KafkaTemplate<String, String>`.
- `src/main/java/dev/pk/demo/service/KafkaConsumer.java` — `@KafkaListener(topics = "${application.kafka.topic.name}")`; stores `lastConsumerRecord` in a field (`getLastConsumerRecord()`).
- `src/main/java/dev/pk/demo/service/ScheduledProducer.java` — Gated by `@ConditionalOnExpression("${application.kafka.scheduled-producer.enabled:false}")`; uses `AtomicInteger` (`key = "key" + i.getAndIncrement()`, `value = "value" + i`, so `key0`/`value1`, etc.) on a 1s fixed delay.
- `src/main/resources/application.yaml` — Targets `localhost:9092`, topic `quickstart-events`, group `demo-consumer-group`, scheduled producer `enabled: true`, OTel sampling `1.0`, OTLP `http://localhost:4318`.
- `src/test/resources/application.yaml` — Points to `${spring.embedded.kafka.brokers}`, `auto-offset-reset: earliest`, scheduled producer `enabled: false`, OTLP export disabled.
- `src/test/java/dev/pk/demo/service/ProducerConsumerWithEmbeddedKafkaTest.java` — `@SpringBootTest` + `@DirtiesContext` + `@EmbeddedKafka` integration test.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :spring-kafka-demo:test
./gradlew :spring-kafka-demo:check
./gradlew :spring-kafka-demo:bootRun
```

## Module Conventions & Gotchas

- `spring-kafka-demo` is **not** in `avroAppModules` in the root `build.gradle.kts`, so `-Dorg.apache.avro.SERIALIZABLE_PACKAGES` is not configured here.
- Keep `application.kafka.scheduled-producer.enabled: false` in `src/test/resources/application.yaml` so background sends do not interfere with `ProducerConsumerWithEmbeddedKafkaTest`.
- `ProducerConsumerWithEmbeddedKafkaTest` waits with `TimeUnit.SECONDS.sleep(1)` before reading `consumer.getLastConsumerRecord()`; `lastConsumerRecord` is non-volatile and only intended for this single-message smoke test.
- No custom REST controllers are defined (only Boot Actuator endpoints via the root build).
- Do not add a dependency on `:order-schemas` unless intentionally migrating this legacy module.
