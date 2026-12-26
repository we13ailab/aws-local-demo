package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.we13ailab.flashsale.entity.OrderEntity;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class MySqlConcurrencyTest {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("flashsale")
            .withUsername("app")
            .withPassword("app");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> 20);
    }

    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired OrderRepository orderRepository;
    @Autowired OutboxRepository outbox;

    @Test
    void concurrentRequestsWithSameIdempotencyKeyCreateOneOrder() throws Exception {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Concurrent idempotency", 1000);
        catalog.adjustStock(product.id(), 10);
        String key = "key-" + UUID.randomUUID();

        List<OrderService.CreateResult> results = concurrently(8,
                index -> orders.create("customer-a", product.id(), 2, key));

        assertEquals(1, results.stream().filter(OrderService.CreateResult::created).count());
        assertEquals(1, results.stream().map(result -> result.order().id()).distinct().count());
        assertEquals(8, catalog.get(product.id()).availableQuantity());
        assertEquals(1L, orderRepository.countByCustomerIdAndIdempotencyKey("customer-a", key));
        String orderId = results.getFirst().order().id();
        assertEquals(1L, outbox.countByAggregateIdAndEventType(orderId, "order.placed"));
    }

    @Test
    void concurrentOrdersCannotOversell() throws Exception {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Concurrent oversell", 1000);
        catalog.adjustStock(product.id(), 5);

        List<Boolean> outcomes = concurrently(12, index -> {
            try {
                orders.create("customer-" + index, product.id(), 1, "key-" + index);
                return true;
            } catch (ApiException error) {
                assertEquals(HttpStatus.CONFLICT, error.status());
                return false;
            }
        });

        assertEquals(5, outcomes.stream().filter(Boolean::booleanValue).count());
        assertEquals(7, outcomes.stream().filter(outcome -> !outcome).count());
        assertEquals(0, catalog.get(product.id()).availableQuantity());
        assertEquals(5L, orderRepository.countByProductId(product.id()));
        List<String> orderIds = orderRepository.findByProductId(product.id()).stream()
                .map(OrderEntity::getId)
                .toList();
        assertEquals(5L, outbox.countByEventTypeAndAggregateIdIn("order.placed", orderIds));
    }

    @Test
    void concurrentCancelsReleaseStockAndPublishOnce() throws Exception {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Concurrent cancel", 1000);
        catalog.adjustStock(product.id(), 3);
        Order order = orders.create("customer-a", product.id(), 2, "cancel-key-" + UUID.randomUUID()).order();
        assertEquals(1, catalog.get(product.id()).availableQuantity());

        List<Order> results = concurrently(8, index -> orders.cancel(order.id()));

        assertTrue(results.stream().allMatch(result -> result.status() == OrderStatus.CANCELLED));
        assertEquals(3, catalog.get(product.id()).availableQuantity());
        assertEquals(1L, outbox.countByAggregateIdAndEventType(order.id(), "order.cancelled"));
        String payload = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
                order.id(), "order.cancelled").orElseThrow().getPayload();
        assertTrue(payload.contains("\"orderId\":\"" + order.id() + "\""));
        assertTrue(payload.contains("\"status\":\"CANCELLED\""));
    }

    private static <T> List<T> concurrently(int tasks, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks);
        CountDownLatch ready = new CountDownLatch(tasks);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int index = 0; index < tasks; index++) {
                int taskIndex = index;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return task.run(taskIndex);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface Task<T> {
        T run(int index) throws Exception;
    }
}
