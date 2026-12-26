package dev.we13ailab.flashsale;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import dev.we13ailab.flashsale.util.RedisKeys;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
        "app.redis.enabled=true",
        "app.redis.product-ttl=30s",
        "app.redis.reservation-ttl=60s",
        "app.redis.rate-limit.max-requests=3",
        "app.redis.rate-limit.window=1m"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class RedisIntegrationTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7.4"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired MeterRegistry meters;
    @Autowired MockMvc mvc;

    @Test
    void productCacheHitMissTtlAndInvalidation() {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Cached product", 1500);
        catalog.adjustStock(product.id(), 5);
        String key = RedisKeys.product(product.id());
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(key)));

        double missesBefore = cacheCount("miss");
        double hitsBefore = cacheCount("hit");
        Product first = catalog.get(product.id());
        assertEquals(5, first.availableQuantity());
        assertEquals(1.0, cacheCount("miss") - missesBefore);
        String cached = redisTemplate.opsForValue().get(key);
        assertNotNull(cached);
        assertTrue(cached.contains("\"availableQuantity\":5"));
        Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 0 && ttl <= 30);

        Product second = catalog.get(product.id());
        assertEquals(first, second);
        assertEquals(1.0, cacheCount("hit") - hitsBefore);

        redisTemplate.delete(key);
        double expiredMisses = cacheCount("miss");
        Product afterExpiry = catalog.get(product.id());
        assertEquals(5, afterExpiry.availableQuantity());
        assertEquals(1.0, cacheCount("miss") - expiredMisses);
        assertTrue(Boolean.TRUE.equals(redisTemplate.hasKey(key)));

        catalog.adjustStock(product.id(), -2);
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(key)));
        assertEquals(3, catalog.get(product.id()).availableQuantity());
    }

    @Test
    void reservationLeaseExpiryNeverCancelsCommittedOrder() {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Lease product", 1500);
        catalog.adjustStock(product.id(), 5);
        assertEquals(5, catalog.get(product.id()).availableQuantity());

        Order order = orders.create("lease-customer-" + UUID.randomUUID(), product.id(), 2,
                "lease-key-" + UUID.randomUUID()).order();
        assertEquals(OrderStatus.PLACED, order.status());
        assertEquals(3, catalog.get(product.id()).availableQuantity());

        String leaseKey = RedisKeys.reservation(order.id());
        assertEquals("PLACED", redisTemplate.opsForValue().get(leaseKey));
        Long ttl = redisTemplate.getExpire(leaseKey, TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 0 && ttl <= 60);

        redisTemplate.delete(leaseKey);
        assertEquals(OrderStatus.PLACED, orders.get(order.id()).status());
        assertEquals(3, catalog.get(product.id()).availableQuantity());

        assertEquals(OrderStatus.CANCELLED, orders.cancel(order.id()).status());
        assertFalse(Boolean.TRUE.equals(redisTemplate.hasKey(leaseKey)));
        assertEquals(5, catalog.get(product.id()).availableQuantity());
    }

    @Test
    void orderRateLimitReturnsTooManyRequestsOverHttp() throws Exception {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Rate limited product", 500);
        catalog.adjustStock(product.id(), 10);
        String customer = "rate-customer-" + UUID.randomUUID();
        for (int index = 0; index < 3; index++) {
            mvc.perform(post("/api/orders")
                            .header("Idempotency-Key", "rate-key-" + index + "-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"customerId\":\"" + customer + "\",\"productId\":" +
                                    product.id() + ",\"quantity\":1}"))
                    .andExpect(status().isCreated());
        }
        mvc.perform(post("/api/orders")
                        .header("Idempotency-Key", "rate-key-over-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customer + "\",\"productId\":" +
                                product.id() + ",\"quantity\":1}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail", containsString("Too many order requests")));

        mvc.perform(post("/api/orders")
                        .header("Idempotency-Key", "rate-key-other-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"other-" + UUID.randomUUID() + "\",\"productId\":" +
                                product.id() + ",\"quantity\":1}"))
                .andExpect(status().isCreated());
        Long ttl = redisTemplate.getExpire(RedisKeys.orderRateLimit(customer), TimeUnit.SECONDS);
        assertTrue(ttl != null && ttl > 0 && ttl <= 60);
    }

    private double cacheCount(String result) {
        Counter counter = meters.get("flashsale.cache")
                .tags("cache", "product", "result", result)
                .counter();
        return counter == null ? 0 : counter.count();
    }
}
