package dev.we13ailab.flashsale.catalog;

public record Product(long id, String sku, String name, long priceCents, int availableQuantity) {}
