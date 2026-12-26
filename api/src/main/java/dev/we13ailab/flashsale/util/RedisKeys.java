package dev.we13ailab.flashsale.util;

public final class RedisKeys {
    private static final String PREFIX = "flashsale:";

    private RedisKeys() {
    }

    public static String product(long productId) {
        return PREFIX + "product:" + productId;
    }

    public static String reservation(String orderId) {
        return PREFIX + "reservation:" + orderId;
    }

    public static String orderRateLimit(String customerId) {
        return PREFIX + "rate:orders:" + customerId;
    }
}
