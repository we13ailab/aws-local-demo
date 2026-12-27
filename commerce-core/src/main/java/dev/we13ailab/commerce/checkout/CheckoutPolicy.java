package dev.we13ailab.commerce.checkout;

/** A business-rule boundary that can be replaced by a workflow-specific policy. */
public interface CheckoutPolicy {
    void validate(CheckoutCommand command);
}
