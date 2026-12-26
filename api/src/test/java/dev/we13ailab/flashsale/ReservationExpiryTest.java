package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import dev.we13ailab.flashsale.service.OrderTransactionService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "app.phase6.expiry.reservation-ttl=0s",
        "app.phase6.expiry.batch-size=10"
})
@ActiveProfiles("test")
class ReservationExpiryTest {
    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired OrderTransactionService transactions;
    @Autowired OutboxRepository outbox;

    @Test
    void expiryReleasesStockAndWritesOneEvent() {
        Product product = catalog.create("expiry-" + UUID.randomUUID(), "Expiry test", 250);
        catalog.adjustStock(product.id(), 2);
        var order = orders.create("expiry-customer", product.id(), 1,
                "expiry-key-" + UUID.randomUUID()).order();

        assertEquals(1, transactions.expireDueReservations());
        assertEquals(OrderStatus.EXPIRED, orders.get(order.id()).status());
        assertEquals(2, catalog.get(product.id()).availableQuantity());
        assertEquals(1, outbox.countByAggregateIdAndEventType(order.id(), "order.expired"));
        assertEquals(0, transactions.expireDueReservations());
        assertThrows(ApiException.class, () -> orders.cancel(order.id()));
    }
}
