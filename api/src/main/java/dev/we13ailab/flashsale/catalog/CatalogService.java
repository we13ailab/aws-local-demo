package dev.we13ailab.flashsale.catalog;

import dev.we13ailab.flashsale.web.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {
    private static final RowMapper<Product> PRODUCT_MAPPER = (rs, rowNum) -> mapProduct(rs);
    private final JdbcTemplate jdbc;

    public CatalogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Product create(String sku, String name, long priceCents) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO products (sku, name, price_cents) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, sku);
            statement.setString(2, name);
            statement.setLong(3, priceCents);
            return statement;
        }, keys);
        return get(keys.getKey().longValue());
    }

    public Product get(long id) {
        return jdbc.query("SELECT id, sku, name, price_cents, available_qty FROM products WHERE id = ?",
                PRODUCT_MAPPER, id).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    @Transactional
    public Product adjustStock(long id, int delta) {
        int changed = jdbc.update("UPDATE products SET available_qty = available_qty + ? " +
                "WHERE id = ? AND available_qty + ? >= 0", delta, id, delta);
        if (changed == 0) {
            get(id);
            throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock for adjustment");
        }
        return get(id);
    }

    private static Product mapProduct(ResultSet rs) throws SQLException {
        return new Product(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                rs.getLong("price_cents"), rs.getInt("available_qty"));
    }
}
