package dev.we13ailab.flashsale.demo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

@Component
public class DemoActivityRecorder {
    private static final int MAX_ENTRIES = 250;
    private final ConcurrentLinkedDeque<DemoActivity> entries = new ConcurrentLinkedDeque<>();
    private final AtomicInteger size = new AtomicInteger();

    public void success(String service, String action, String message) {
        record(service, action, "ok", message, Map.of());
    }

    public void success(String service, String action, String message, Map<String, Object> details) {
        record(service, action, "ok", message, details);
    }

    public void info(String service, String action, String message, Map<String, Object> details) {
        record(service, action, "info", message, details);
    }

    public void error(String service, String action, String message, Map<String, Object> details) {
        record(service, action, "error", message, details);
    }

    public void record(String service, String action, String status, String message,
                       Map<String, Object> details) {
        Map<String, Object> copy = details == null || details.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(details));
        entries.addFirst(new DemoActivity(UUID.randomUUID().toString(), Instant.now(),
                service, action, status, message, copy));
        while (size.incrementAndGet() > MAX_ENTRIES) {
            if (entries.pollLast() != null) {
                size.decrementAndGet();
            }
        }
    }

    public List<DemoActivity> recent(int limit) {
        int max = Math.max(1, Math.min(limit, MAX_ENTRIES));
        List<DemoActivity> result = new ArrayList<>(max);
        for (DemoActivity entry : entries) {
            result.add(entry);
            if (result.size() == max) {
                break;
            }
        }
        return result;
    }

    public void clear() {
        entries.clear();
        size.set(0);
    }
}
