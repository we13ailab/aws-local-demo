package dev.we13ailab.flashsale.model;

public record Product(long id, String sku, String name, long priceCents, int availableQuantity) {}
