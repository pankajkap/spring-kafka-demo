description = "Kafka Streams join patterns (KStream-KStream, KStream-KTable, KStream-GlobalKTable)"

dependencies {
    implementation(project(":order-schemas"))
    implementation(libs.spring.cloud.stream.binder.kafka.streams)
    implementation(libs.confluent.kafka.streams.avro.serde)

    testImplementation(libs.kafka.streams.test.utils)
}
