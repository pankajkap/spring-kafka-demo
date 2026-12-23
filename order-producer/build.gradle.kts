description = "Avro event producer and scenario simulator for Order KStreams modules"

dependencies {
    implementation(project(":order-schemas"))
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.confluent.kafka.avro.serializer)

    testImplementation(libs.spring.boot.starter.kafka.test)
}
