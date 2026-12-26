package dev.we13ailab.flashsale.messaging;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class StatusEventParser {
    private final ObjectMapper json;

    public StatusEventParser(ObjectMapper json) {
        this.json = json;
    }

    public StatusEventMessage parse(String body) {
        JsonNode node = json.readTree(body);
        if (node.has("Message") && !node.has("eventId")) {
            node = json.readTree(node.get("Message").asString());
        }
        return new StatusEventMessage(
                requiredText(node, "eventId"),
                requiredText(node, "eventType"),
                requiredText(node, "orderId"),
                requiredText(node, "status"),
                requiredLong(node, "occurredAtMillis"));
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asString().isBlank()) {
            throw new IllegalArgumentException("Missing status event field: " + field);
        }
        return value.asString();
    }

    private static long requiredLong(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isNumber()) {
            throw new IllegalArgumentException("Missing status event field: " + field);
        }
        return value.asLong();
    }
}
