package dev.we13ailab.flashsale.ratelimit;

public interface OrderRateLimiter {
    void check(String customerId);
}
