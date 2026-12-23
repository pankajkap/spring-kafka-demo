package dev.pk.order.producer.config;

import io.confluent.kafka.serializers.AbstractKafkaSchemaSerDeConfig;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.Map;

/**
 * Kafka configuration declaring the producer topics and {@link KafkaTemplate} beans
 * for Avro {@link SpecificRecord} events and raw poison-pill strings.
 */
@Configuration
public class KafkaProducerConfig {

    /**
     * Declares the orders topic with 3 partitions and replication factor 1.
     *
     * @param topics configured topic names
     * @return the orders topic definition
     */
    @Bean
    NewTopic ordersTopic(KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.orders()).partitions(3).replicas(1).build();
    }

    /**
     * Declares the payments topic with 3 partitions and replication factor 1.
     *
     * @param topics configured topic names
     * @return the payments topic definition
     */
    @Bean
    NewTopic paymentsTopic(KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.payments()).partitions(3).replicas(1).build();
    }

    /**
     * Declares the compacted customers reference topic with 3 partitions and replication factor 1.
     *
     * @param topics configured topic names
     * @return the compacted customers topic definition
     */
    @Bean
    NewTopic customersTopic(KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.customers()).partitions(3).replicas(1).compact().build();
    }

    /**
     * Declares the compacted products reference topic with 3 partitions and replication factor 1.
     *
     * @param topics configured topic names
     * @return the compacted products topic definition
     */
    @Bean
    NewTopic productsTopic(KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.products()).partitions(3).replicas(1).compact().build();
    }

    /**
     * Creates the primary {@link KafkaTemplate} configured with {@link KafkaAvroSerializer}
     * and automatic schema registration.
     *
     * @param bootstrapServers Kafka bootstrap server addresses
     * @param schemaRegistryUrl Confluent Schema Registry URL
     * @param observationEnabled whether Micrometer observation is enabled on the template
     * @return configured Avro Kafka template
     */
    @Bean
    @Primary
    @Qualifier("avroKafkaTemplate")
    KafkaTemplate<String, SpecificRecord> avroKafkaTemplate(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
            @Value("${spring.kafka.producer.properties.schema.registry.url}") String schemaRegistryUrl,
            @Value("${spring.kafka.template.observation-enabled:false}") boolean observationEnabled
    ) {
        Map<String, Object> props = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, KafkaAvroSerializer.class,
                AbstractKafkaSchemaSerDeConfig.SCHEMA_REGISTRY_URL_CONFIG, schemaRegistryUrl,
                AbstractKafkaSchemaSerDeConfig.AUTO_REGISTER_SCHEMAS, true
        );
        KafkaTemplate<String, SpecificRecord> template =
                new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
        template.setObservationEnabled(observationEnabled);
        return template;
    }

    /**
     * Separate raw String template used exclusively to send poison-pill records
     * for demonstrating Kafka Streams deserialization DLQ handling.
     *
     * @param bootstrapServers Kafka bootstrap server addresses
     * @return configured raw string Kafka template
     */
    @Bean
    @Qualifier("rawStringKafkaTemplate")
    KafkaTemplate<String, String> rawStringKafkaTemplate(
            @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers
    ) {
        Map<String, Object> props = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class
        );
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props));
    }
}
