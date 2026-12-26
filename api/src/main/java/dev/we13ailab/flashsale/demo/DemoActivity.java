package dev.we13ailab.flashsale.demo;

import java.time.Instant;
import java.util.Map;

public record DemoActivity(String id, Instant timestamp, String service, String action,
                           String status, String message, Map<String, Object> details) {}
