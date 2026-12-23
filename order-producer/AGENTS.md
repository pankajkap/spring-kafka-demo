# order-producer

Spring Boot Avro event producer and scenario simulator (`dev.pk.order.producer`, port `8090`). Depends on `:order-schemas`, `spring-boot-starter-kafka`, and `confluent-kafka-avro-serializer`.

## Key Files

- `build.gradle.kts` — Dependencies on `:order-schemas`, `spring-boot-starter-kafka`, `confluent-kafka-avro-serializer`, and test `spring-boot-starter-kafka-test`.
- `src/main/java/dev/pk/order/producer/OrderProducerApplication.java` — `@EnableScheduling` + `@EnableConfigurationProperties(KafkaTopicsProperties.class)`.
- `src/main/java/dev/pk/order/producer/config/KafkaTopicsProperties.java` — `@ConfigurationProperties(prefix = "application.kafka.topics")` record (`orders`, `payments`, `customers`, `products`).
- `src/main/java/dev/pk/order/producer/config/KafkaProducerConfig.java` — Declares the 4 `NewTopic` beans (3 partitions, RF 1; `customers` and `products` compacted) and two `KafkaTemplate` beans:
  - `@Primary @Qualifier("avroKafkaTemplate")` `KafkaTemplate<String, SpecificRecord>` with `KafkaAvroSerializer`, `AUTO_REGISTER_SCHEMAS=true`, and observation enabled from `spring.kafka.template.observation-enabled`.
  - `@Qualifier("rawStringKafkaTemplate")` `KafkaTemplate<String, String>` used solely for poison-pill payloads.
- `src/main/java/dev/pk/order/producer/service/OrderEventProducer.java` — Publishes orders, payments (keyed by `orderId`), customers, products, poison pills, reference seed data, and randomized order/payment outcomes (~75% matching `CAPTURED`, ~15% `DECLINED` at 90% amount, ~10% skipped).
- `src/main/java/dev/pk/order/producer/service/SampleCatalog.java` — Fixed catalog of 6 `Customer`s (`cust-1`..`cust-6`) and 8 `Product`s (`prod-1`..`prod-8`), plus random `Order` (1–4 items) and `PaymentEvent` (+200–5,000 ms offset) builders.
- `src/main/java/dev/pk/order/producer/service/ScheduledOrderGenerator.java` — Conditional on `application.producer.scheduled.enabled=true`; seeds reference data on `ApplicationReadyEvent` and emits events every `interval-ms` (~15% backdated 3–12s).
- `src/main/java/dev/pk/order/producer/api/ProducerController.java` — REST endpoints under `/api/scenarios/*`, `/api/orders`, and `/api/payments`.
- `src/test/java/dev/pk/order/producer/OrderProducerEmbeddedKafkaTest.java` — `@SpringBootTest` + `@DirtiesContext` + `@EmbeddedKafka` verifying all 4 Avro topics round-trip with `mock://order-producer-test`.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :order-producer:test
./gradlew :order-producer:check
./gradlew :order-producer:bootRun
```

## Module Conventions & Gotchas

- Always inject `KafkaTemplate` with `@Qualifier("avroKafkaTemplate")` or `@Qualifier("rawStringKafkaTemplate")` to avoid ambiguity.
- Keep `PaymentEvent` keyed by `order.getOrderId()` (not `paymentId`) so `kstreams-joins` can join `orders` and `payments` without repartitioning.
- Scale all `BigDecimal` values to `2` with `RoundingMode.HALF_UP` and truncate `Instant` timestamps to `ChronoUnit.MILLIS` when building Avro records.
- Use `AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG` (not deprecated `AbstractKafkaAvroSerDeConfig`).
- `KafkaProducerConfig` reads `spring.kafka.producer.properties.schema.registry.url` directly via `@Value`.
- `application.producer.scheduled.enabled` must stay `false` in `src/test/resources/application.yaml` so tests remain deterministic.
- `OrderProducerEmbeddedKafkaTest` relies on `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` (configured in root `build.gradle.kts` under `avroAppModules`).
- No Bean Validation (`@Valid`) is configured on `OrderRequest` / `PaymentRequest` — `ProducerController` fills defaults for optional fields only.
