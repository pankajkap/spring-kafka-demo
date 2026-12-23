package dev.pk.kstreams.windowing;

import dev.pk.order.avro.WindowedOrderSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.kstream.Windowed;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.QueryableStoreTypes;
import org.apache.kafka.streams.state.ReadOnlySessionStore;
import org.apache.kafka.streams.state.ReadOnlyWindowStore;
import org.springframework.cloud.stream.binder.kafka.streams.InteractiveQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing interactive queries over the Kafka Streams window and session
 * state stores defined in {@link WindowingOrderTopology}.
 */
@RestController
@RequestMapping("/api/windows")
public class WindowQueryController {

    private static final Instant MAX_WINDOW_TIME = Instant.ofEpochMilli(Long.MAX_VALUE);

    private final InteractiveQueryService interactiveQueryService;

    /**
     * Creates the controller with the given Kafka Streams interactive query service.
     *
     * @param interactiveQueryService service used to locate queryable state stores
     */
    public WindowQueryController(InteractiveQueryService interactiveQueryService) {
        this.interactiveQueryService = interactiveQueryService;
    }

    /**
     * Fetches all windowed order summaries for a given window type and key.
     *
     * @param type window type ({@code tumbling}, {@code hopping}, {@code sliding}, or
     *             {@code session}, case-insensitive)
     * @param key  grouping key (order channel for tumbling/hopping, customer ID for
     *             sliding/session)
     * @return {@code 200 OK} with matching window summaries, or {@code 400 Bad Request}
     *         if {@code type} is not supported
     */
    @GetMapping("/{type}/{key}")
    public ResponseEntity<List<WindowSummaryResponse>> getWindows(
            @PathVariable String type, @PathVariable String key) {
        String normalizedType = type.toLowerCase(Locale.ROOT);
        return switch (normalizedType) {
            case "tumbling" -> ResponseEntity.ok(
                    queryWindowStore(WindowingOrderTopology.TUMBLING_STORE, WindowingOrderTopology.TUMBLING_TYPE, true, key));
            case "hopping" -> ResponseEntity.ok(
                    queryWindowStore(WindowingOrderTopology.HOPPING_STORE, WindowingOrderTopology.HOPPING_TYPE, false, key));
            case "sliding" -> ResponseEntity.ok(
                    queryWindowStore(WindowingOrderTopology.SLIDING_STORE, WindowingOrderTopology.SLIDING_TYPE, false, key));
            case "session" -> ResponseEntity.ok(querySessionStore(key));
            default -> ResponseEntity.badRequest().build();
        };
    }

    private List<WindowSummaryResponse> queryWindowStore(
            String storeName, String windowType, boolean isFinal, String key) {
        ReadOnlyWindowStore<String, WindowedOrderSummary> store =
                interactiveQueryService.getQueryableStore(storeName, QueryableStoreTypes.windowStore());
        List<WindowSummaryResponse> results = new ArrayList<>();
        try (KeyValueIterator<Windowed<String>, WindowedOrderSummary> iterator =
                store.fetch(key, key, Instant.EPOCH, MAX_WINDOW_TIME)) {
            while (iterator.hasNext()) {
                KeyValue<Windowed<String>, WindowedOrderSummary> entry = iterator.next();
                if (entry.value != null) {
                    results.add(toResponse(entry.key, entry.value, windowType, isFinal));
                }
            }
        }
        return results;
    }

    private List<WindowSummaryResponse> querySessionStore(String key) {
        ReadOnlySessionStore<String, WindowedOrderSummary> store = interactiveQueryService.getQueryableStore(
                WindowingOrderTopology.SESSION_STORE, QueryableStoreTypes.sessionStore());
        List<WindowSummaryResponse> results = new ArrayList<>();
        try (KeyValueIterator<Windowed<String>, WindowedOrderSummary> iterator = store.fetch(key)) {
            while (iterator.hasNext()) {
                KeyValue<Windowed<String>, WindowedOrderSummary> entry = iterator.next();
                if (entry.value != null) {
                    results.add(toResponse(entry.key, entry.value, WindowingOrderTopology.SESSION_TYPE, true));
                }
            }
        }
        return results;
    }

    private static WindowSummaryResponse toResponse(
            Windowed<String> windowedKey, WindowedOrderSummary summary, String windowType, boolean isFinal) {
        return new WindowSummaryResponse(
                windowedKey.key(),
                windowType,
                windowedKey.window().startTime(),
                windowedKey.window().endTime(),
                summary.getOrderCount(),
                summary.getCurrency(),
                summary.getTotalRevenue(),
                summary.getAverageOrderValue(),
                isFinal);
    }

    /**
     * JSON response payload representing a single windowed order summary.
     *
     * @param key               grouping key for the window
     * @param windowType        window type label ({@code TUMBLING}, {@code HOPPING},
     *                          {@code SLIDING}, or {@code SESSION})
     * @param windowStart       inclusive window start timestamp
     * @param windowEnd         window end timestamp
     * @param orderCount        number of orders aggregated in the window
     * @param currency          currency code of the revenue figures
     * @param totalRevenue      total revenue in the window
     * @param averageOrderValue average order value in the window
     * @param isFinal           {@code true} for suppressed/finalized window results,
     *                          {@code false} for live updates
     */
    public record WindowSummaryResponse(
            String key,
            String windowType,
            Instant windowStart,
            Instant windowEnd,
            long orderCount,
            String currency,
            BigDecimal totalRevenue,
            BigDecimal averageOrderValue,
            boolean isFinal) {}
}
