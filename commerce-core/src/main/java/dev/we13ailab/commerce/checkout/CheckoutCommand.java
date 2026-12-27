package dev.we13ailab.commerce.checkout;

/** A use-case neutral request to buy a quantity of a catalog item. */
public record CheckoutCommand(String customerId, long productId, int quantity) {
}
