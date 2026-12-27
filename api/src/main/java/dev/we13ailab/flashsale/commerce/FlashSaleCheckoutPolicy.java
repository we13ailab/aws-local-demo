package dev.we13ailab.flashsale.commerce;

import dev.we13ailab.commerce.checkout.CheckoutCommand;
import dev.we13ailab.commerce.checkout.CheckoutFailure;
import dev.we13ailab.commerce.checkout.CheckoutPolicy;
import dev.we13ailab.commerce.checkout.CheckoutRejectedException;
import dev.we13ailab.commerce.checkout.StandardCheckoutPolicy;
import dev.we13ailab.flashsale.config.CommerceProperties;
import java.time.Clock;
import java.time.Instant;

/** Campaign rules kept outside the reusable checkout orchestration. */
public final class FlashSaleCheckoutPolicy implements CheckoutPolicy {
    private static final CheckoutPolicy STANDARD_POLICY = new StandardCheckoutPolicy();
    private final CommerceProperties.FlashSale campaign;
    private final Clock clock;

    public FlashSaleCheckoutPolicy(CommerceProperties.FlashSale campaign, Clock clock) {
        if (campaign.maxQuantityPerOrder() < 1) {
            throw new IllegalArgumentException("Flash-sale maximum quantity must be positive");
        }
        if (campaign.startsAt() != null && campaign.endsAt() != null
                && !campaign.startsAt().isBefore(campaign.endsAt())) {
            throw new IllegalArgumentException("Flash-sale start must be before its end");
        }
        this.campaign = campaign;
        this.clock = clock;
    }

    @Override
    public void validate(CheckoutCommand command) {
        STANDARD_POLICY.validate(command);
        Instant now = clock.instant();
        if (campaign.startsAt() != null && now.isBefore(campaign.startsAt())) {
            throw new CheckoutRejectedException(CheckoutFailure.POLICY_REJECTED,
                    "The sale has not started");
        }
        if (campaign.endsAt() != null && !now.isBefore(campaign.endsAt())) {
            throw new CheckoutRejectedException(CheckoutFailure.POLICY_REJECTED,
                    "The sale has ended");
        }
        if (command.quantity() > campaign.maxQuantityPerOrder()) {
            throw new CheckoutRejectedException(CheckoutFailure.POLICY_REJECTED,
                    "Order exceeds the campaign quantity limit");
        }
    }
}
