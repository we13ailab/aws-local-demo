package dev.we13ailab.flashsale.config;

import dev.we13ailab.commerce.checkout.CheckoutPolicy;
import dev.we13ailab.commerce.checkout.StandardCheckoutPolicy;
import dev.we13ailab.flashsale.commerce.FlashSaleCheckoutPolicy;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(CommerceProperties.class)
public class CommerceConfiguration {
    @Bean
    Clock commerceClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.commerce", name = "checkout-policy", havingValue = "standard",
            matchIfMissing = true)
    CheckoutPolicy standardCheckoutPolicy() {
        return new StandardCheckoutPolicy();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.commerce", name = "checkout-policy", havingValue = "flash-sale")
    CheckoutPolicy flashSaleCheckoutPolicy(CommerceProperties properties, Clock commerceClock) {
        return new FlashSaleCheckoutPolicy(properties.flashSale(), commerceClock);
    }
}
