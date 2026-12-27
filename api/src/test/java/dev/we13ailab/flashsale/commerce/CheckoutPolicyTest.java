package dev.we13ailab.flashsale.commerce;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.we13ailab.commerce.checkout.CheckoutCommand;
import dev.we13ailab.commerce.checkout.CheckoutFailure;
import dev.we13ailab.commerce.checkout.CheckoutPolicy;
import dev.we13ailab.commerce.checkout.CheckoutRejectedException;
import dev.we13ailab.commerce.checkout.StandardCheckoutPolicy;
import dev.we13ailab.flashsale.config.CommerceProperties;
import dev.we13ailab.flashsale.config.CommerceConfiguration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.assertj.core.api.Assertions;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.junit.jupiter.api.Test;

class CheckoutPolicyTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(CommerceConfiguration.class);
    private static final Instant NOW = Instant.parse("2026-12-27T00:00:00Z");
    private static final CheckoutCommand COMMAND = new CheckoutCommand("customer-a", 42, 2);

    @Test
    void standardPolicyAcceptsAValidPurchaseWithoutCampaignRules() {
        new StandardCheckoutPolicy().validate(COMMAND);
    }

    @Test
    void standardPolicyIsTheSharedDefault() {
        contextRunner.run(context -> Assertions.assertThat(context.getBean(CheckoutPolicy.class))
                .isInstanceOf(StandardCheckoutPolicy.class));
    }

    @Test
    void flashSalePolicyCanBeSelectedAndBoundFromConfiguration() {
        contextRunner.withPropertyValues(
                "app.commerce.checkout-policy=flash-sale",
                "app.commerce.flash-sale.max-quantity-per-order=4",
                "app.commerce.flash-sale.starts-at=2026-12-27T00:00:00Z")
                .run(context -> Assertions.assertThat(context.getBean(CheckoutPolicy.class))
                        .isInstanceOf(FlashSaleCheckoutPolicy.class));
    }

    @Test
    void flashSalePolicyAppliesCampaignWindowAndQuantityCap() {
        var campaign = new CommerceProperties.FlashSale(3,
                NOW.minusSeconds(60), NOW.plusSeconds(60));
        var policy = new FlashSaleCheckoutPolicy(campaign, Clock.fixed(NOW, ZoneOffset.UTC));

        policy.validate(COMMAND);
        assertEquals(CheckoutFailure.POLICY_REJECTED, assertThrows(CheckoutRejectedException.class,
                () -> policy.validate(new CheckoutCommand("customer-a", 42, 4))).failure());
    }

    @Test
    void flashSalePolicyRejectsRequestsOutsideTheCampaignWindow() {
        var campaign = new CommerceProperties.FlashSale(3,
                NOW.plusSeconds(60), NOW.plusSeconds(120));
        var policy = new FlashSaleCheckoutPolicy(campaign, Clock.fixed(NOW, ZoneOffset.UTC));

        assertEquals(CheckoutFailure.POLICY_REJECTED, assertThrows(CheckoutRejectedException.class,
                () -> policy.validate(COMMAND)).failure());
    }
}
