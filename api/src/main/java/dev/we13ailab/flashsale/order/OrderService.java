package dev.we13ailab.flashsale.order;

import dev.we13ailab.flashsale.catalog.CatalogService;
import dev.we13ailab.flashsale.catalog.Product;
import dev.we13ailab.flashsale.web.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {
    private static final RowMapper<Order> ORDER_MAPPER = (rs, rowNum) -> mapOrder(rs);
    private final JdbcTemplate jdbc;
    private final CatalogService catalog;
    private final TransactionTemplate transactions;

    public OrderService(JdbcTemplate jdbc, CatalogService catalog, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.transactions = transactions;
    }

    public CreateResult create(String customerId, long productId, int quantity, String idempotencyKey) {
        Order previous = findByKey(customerId, idempotencyKey);
        if (previous != null) return existingResult(previous, productId, quantity);

        try {
            Order created = transactions.execute(status -> {
                Product product = catalog.get(productId);
                int changed = jdbc.update("UPDATE products SET available_qty = available_qty - ? " +
                        "WHERE id = ? AND available_qty >= ?", quantity, productId, quantity);
                if (changed == 0) throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock");

                String id = UUID.randomUUID().toString();
                jdbc.update("INSERT INTO orders (id, customer_id, product_id, quantity, unit_price_cents, status, idempotency_key) " +
                                "VALUES (?, ?, ?, ?, ?, 'PLACED', ?)",
                        id, customerId, productId, quantity, product.priceCents(), idempotencyKey);
                insertEvent(id, "order.placed", "PLACED");
                return get(id);
            });
            return new CreateResult(created, true);
        } catch (DuplicateKeyException duplicate) {
            Order winner = findByKey(customerId, idempotencyKey);
            if (winner == null) throw duplicate;
            return existingResult(winner, productId, quantity);
        } catch (ApiException conflict) {
            // A concurrent request with this key may have consumed the last units first.
            Order winner = findByKey(customerId, idempotencyKey);
            if (winner != null) return existingResult(winner, productId, quantity);
            throw conflict;
        }
    }

    public Order get(String id) {
        return jdbc.query("SELECT id, customer_id, product_id, quantity, unit_price_cents, status, created_at " +
                        "FROM orders WHERE id = ?", ORDER_MAPPER, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    public Order cancel(String id) {
        return transactions.execute(status -> {
            Order order = get(id);
            if (order.status().equals("CANCELLED")) return order;
            if (!order.status().equals("PLACED"))
                throw new ApiException(HttpStatus.CONFLICT, "Order can no longer be cancelled");
            int changed = jdbc.update("UPDATE orders SET status = 'CANCELLED' WHERE id = ? AND status = 'PLACED'", id);
            if (changed == 0) throw new ApiException(HttpStatus.CONFLICT, "Order state changed; retry");
            jdbc.update("UPDATE products SET available_qty = available_qty + ? WHERE id = ?",
                    order.quantity(), order.productId());
            insertEvent(id, "order.cancelled", "CANCELLED");
            return get(id);
        });
    }

    private Order findByKey(String customerId, String key) {
        return jdbc.query("SELECT id, customer_id, product_id, quantity, unit_price_cents, status, created_at " +
                        "FROM orders WHERE customer_id = ? AND idempotency_key = ?", ORDER_MAPPER,
                customerId, key).stream().findFirst().orElse(null);
    }

    private CreateResult existingResult(Order existing, long productId, int quantity) {
        if (existing.productId() != productId || existing.quantity() != quantity)
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency key was used for another order");
        return new CreateResult(existing, false);
    }

    private void insertEvent(String orderId, String type, String status) {
        String payload = "{\"orderId\":\"" + orderId + "\",\"status\":\"" + status + "\"}";
        jdbc.update("INSERT INTO outbox_events (id, aggregate_id, event_type, payload) VALUES (?, ?, ?, ?)",
                UUID.randomUUID().toString(), orderId, type, payload);
    }

    private static Order mapOrder(ResultSet rs) throws SQLException {
        return new Order(rs.getString("id"), rs.getString("customer_id"), rs.getLong("product_id"),
                rs.getInt("quantity"), rs.getLong("unit_price_cents"), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant());
    }

    public record CreateResult(Order order, boolean created) {}
}
