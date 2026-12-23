# order-schemas

Shared `java-library` module compiling Avro `.avsc` schemas into `dev.pk.order.avro.*` `SpecificRecord` classes. Listed in `libraryModules` in the root `build.gradle.kts`, so it does **not** receive Spring Boot, webmvc, actuator, OTel, or `spring-cloud-dependencies`.

## Key Files

- `build.gradle.kts` — Registers `generateAvro` (`JavaExec` running `org.apache.avro.tool.Main`), excludes `org.eclipse.jetty` from the `avroTools` configuration (Jetty 9.4.x is EOL and unused by `compile schema`), attaches `build/generated/sources/avro/java/main` to `main`, and sets `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` on `test`.
- `src/main/avro/common/*.avsc` — 7 shared records/enums (`Address`, `CustomerTier`, `OrderChannel`, `OrderItem`, `OrderStatus`, `PaymentMethod`, `PaymentStatus`).
- `src/main/avro/event/*.avsc` — 4 source event/reference schemas (`Customer`, `Order`, `PaymentEvent`, `Product`).
- `src/main/avro/derived/*.avsc` — 6 topology output schemas (`CustomerOrderStats`, `EnrichedOrder`, `EnrichedOrderItem`, `OrderLineItemEvent`, `OrderPaymentJoinResult`, `WindowedOrderSummary`).
- `src/test/java/dev/pk/order/avro/OrderSchemaSmokeTest.java` — Pure JUnit 5 round-trip tests checking `String`, `BigDecimal`, `Instant`, and nullable unions.

## Commands

Run from repo root using `./gradlew`:

```bash
./gradlew :order-schemas:generateAvro
./gradlew :order-schemas:test
./gradlew :order-schemas:check
```

## Module Conventions & Gotchas

- **Namespace**: All schemas use `"namespace": "dev.pk.order.avro"`.
- **Compilation order**: `generateAvro` collects files in `common`, then `event`, then `derived` (sorted by filename within each directory). Put any new base enum/record under `common/`, source topic schema under `event/`, and downstream output schema under `derived/`.
- **Clean regeneration**: `generateAvro` deletes and recreates `build/generated/sources/avro/java/main` before compiling; do not put hand-written code there.
- **Compiler flags**: `-string -bigDecimal` are required so consumers receive `String` and `BigDecimal`. All decimal fields use scale `2` (`precision: 12`, or `16` for aggregated totals `totalSpent` and `totalRevenue`); callers must scale values with `RoundingMode.HALF_UP`.
- **Schema evolution**: Downstream modules auto-register schemas with Confluent Schema Registry (`auto.register.schemas: true` in `order-producer`). Nullable fields use `["null", <type>]` with `"default": null`.
- **Security property**: Keep `-Dorg.apache.avro.SERIALIZABLE_PACKAGES=dev.pk.order.avro` on any test or runtime JVM deserializing these classes (Avro 1.12.2 policy).
- **Keep dependency-light**: Only `api(libs.avro)`, `avroTools(libs.avro.tools)`, and JUnit 5 test deps belong here.
