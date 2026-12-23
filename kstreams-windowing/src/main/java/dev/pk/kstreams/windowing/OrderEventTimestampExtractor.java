package dev.pk.kstreams.windowing;

import dev.pk.order.avro.Order;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.streams.processor.TimestampExtractor;

/**
 * Kafka Streams {@link TimestampExtractor} that uses an {@link Order}'s event time
 * ({@code orderTime}) when present.
 */
public class OrderEventTimestampExtractor implements TimestampExtractor {

    /**
     * Extracts the record timestamp in epoch milliseconds.
     *
     * <p>Returns {@code order.getOrderTime().toEpochMilli()} when the record value is an
     * {@link Order} with a non-null {@code orderTime}; otherwise falls back to
     * {@code partitionTime} when non-negative, or {@code record.timestamp()}.
     *
     * @param record        the consumed Kafka record
     * @param partitionTime the highest timestamp seen so far for the partition
     * @return the extracted event timestamp in epoch milliseconds
     */
    @Override
    public long extract(ConsumerRecord<Object, Object> record, long partitionTime) {
        if (record.value() instanceof Order order && order.getOrderTime() != null) {
            return order.getOrderTime().toEpochMilli();
        }
        return partitionTime >= 0 ? partitionTime : record.timestamp();
    }
}
