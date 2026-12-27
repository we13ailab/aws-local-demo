package dev.we13ailab.flashsale.config;

import java.time.Instant;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.commerce")
public record CommerceProperties(String checkoutPolicy, FlashSale flashSale) {
    public record FlashSale(int maxQuantityPerOrder, Instant startsAt, Instant endsAt) {
    }
}
