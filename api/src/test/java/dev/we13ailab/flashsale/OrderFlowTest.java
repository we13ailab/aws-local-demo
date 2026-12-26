package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.we13ailab.flashsale.catalog.CatalogService;
import dev.we13ailab.flashsale.catalog.Product;
import dev.we13ailab.flashsale.order.OrderService;
import dev.we13ailab.flashsale.web.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class OrderFlowTest {
    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired JdbcTemplate jdbc;

    @Test
    void orderIsIdempotentAndCannotOversell() {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Demo", 1299);
        catalog.adjustStock(product.id(), 3);

        var first = orders.create("customer-a", product.id(), 2, "key-" + UUID.randomUUID());
        assertTrue(first.created());
        assertEquals(1, catalog.get(product.id()).availableQuantity());

        var again = orders.create("customer-a", product.id(), 2, findKey(first.order().id()));
        assertEquals(first.order().id(), again.order().id());
        assertEquals(false, again.created());
        assertEquals(1, catalog.get(product.id()).availableQuantity());

        assertThrows(ApiException.class,
                () -> orders.create("customer-b", product.id(), 2, "other-" + UUID.randomUUID()));
        assertEquals(1, catalog.get(product.id()).availableQuantity());
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?", Long.class, first.order().id()));

        assertEquals("CANCELLED", orders.cancel(first.order().id()).status());
        assertEquals(3, catalog.get(product.id()).availableQuantity());
        orders.cancel(first.order().id());
        assertEquals(3, catalog.get(product.id()).availableQuantity());
        assertEquals(2L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?", Long.class, first.order().id()));
    }

    private String findKey(String orderId) {
        return jdbc.queryForObject("SELECT idempotency_key FROM orders WHERE id = ?", String.class, orderId);
    }
}
