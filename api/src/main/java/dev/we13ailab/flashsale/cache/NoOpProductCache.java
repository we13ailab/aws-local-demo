package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.model.Product;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "false")
public class NoOpProductCache implements ProductCache {
    @Override
    public Optional<Product> get(long productId) {
        return Optional.empty();
    }

    @Override
    public void put(Product product) {
    }

    @Override
    public void evict(long productId) {
    }
}
