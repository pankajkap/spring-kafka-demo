dependencies {
    implementation(project(":order-schemas"))
    implementation(libs.spring.cloud.stream.binder.kafka.streams)
    implementation(libs.confluent.kafka.streams.avro.serde)

    testImplementation(libs.kafka.streams.test.utils)
}
