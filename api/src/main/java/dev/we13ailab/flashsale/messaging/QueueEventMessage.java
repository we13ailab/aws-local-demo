package dev.we13ailab.flashsale.messaging;

public record QueueEventMessage(String eventId, String eventType, String aggregateId, String payload) {}
