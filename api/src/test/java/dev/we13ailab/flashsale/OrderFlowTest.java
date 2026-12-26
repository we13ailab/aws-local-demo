package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class OrderFlowTest {
    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired OutboxRepository outbox;

    @Test
    void orderIsIdempotentAndCannotOversell() {
        Product product = catalog.create("sku-" + UUID.randomUUID(), "Demo", 1299);
        catalog.adjustStock(product.id(), 3);
        String key = "key-" + UUID.randomUUID();

        var first = orders.create("customer-a", product.id(), 2, key);
        assertTrue(first.created());
        assertEquals(1, catalog.get(product.id()).availableQuantity());

        var again = orders.create("customer-a", product.id(), 2, key);
        assertEquals(first.order().id(), again.order().id());
        assertEquals(false, again.created());
        assertEquals(1, catalog.get(product.id()).availableQuantity());

        assertThrows(ApiException.class,
                () -> orders.create("customer-b", product.id(), 2, "other-" + UUID.randomUUID()));
        assertEquals(1, catalog.get(product.id()).availableQuantity());
        assertEquals(1L, outbox.countByAggregateId(first.order().id()));
        String placedPayload = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
                first.order().id(), "order.placed").orElseThrow().getPayload();
        assertTrue(placedPayload.contains("\"orderId\":\"" + first.order().id() + "\""));
        assertTrue(placedPayload.contains("\"status\":\"PLACED\""));

        assertEquals(OrderStatus.CANCELLED, orders.cancel(first.order().id()).status());
        assertEquals(3, catalog.get(product.id()).availableQuantity());
        orders.cancel(first.order().id());
        assertEquals(3, catalog.get(product.id()).availableQuantity());
        assertEquals(2L, outbox.countByAggregateId(first.order().id()));
    }
}
