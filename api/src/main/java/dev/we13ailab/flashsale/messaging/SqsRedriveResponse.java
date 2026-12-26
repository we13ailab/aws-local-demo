package dev.we13ailab.flashsale.messaging;

public record SqsRedriveResponse(String sourceQueue, String destinationQueue, String taskHandle) {}
