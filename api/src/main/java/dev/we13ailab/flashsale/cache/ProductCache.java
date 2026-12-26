package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.model.Product;
import java.util.Optional;

public interface ProductCache {
    Optional<Product> get(long productId);

    void put(Product product);

    void evict(long productId);
}
