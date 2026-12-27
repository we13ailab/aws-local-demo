package dev.we13ailab.commerce.checkout;

/** General purchase invariants without sale-campaign constraints. */
public final class StandardCheckoutPolicy implements CheckoutPolicy {
    @Override
    public void validate(CheckoutCommand command) {
        if (command.customerId() == null || command.customerId().isBlank()) {
            throw new CheckoutRejectedException(CheckoutFailure.INVALID_REQUEST, "Customer is required");
        }
        if (command.productId() < 1 || command.quantity() < 1) {
            throw new CheckoutRejectedException(CheckoutFailure.INVALID_REQUEST,
                    "Product and quantity must be positive");
        }
    }
}
