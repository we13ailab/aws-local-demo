package dev.we13ailab.commerce.checkout;

public final class CheckoutRejectedException extends RuntimeException {
    private final CheckoutFailure failure;

    public CheckoutRejectedException(CheckoutFailure failure, String message) {
        super(message);
        this.failure = failure;
    }

    public CheckoutFailure failure() {
        return failure;
    }
}
