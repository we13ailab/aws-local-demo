package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.cache.ProductCache;
import dev.we13ailab.flashsale.cache.ProductCacheInvalidator;
import dev.we13ailab.flashsale.entity.ProductEntity;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.repository.ProductRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final ProductRepository products;
    private final ProductCache cache;
    private final ProductCacheInvalidator invalidator;

    public CatalogService(ProductRepository products, ProductCache cache,
                          ProductCacheInvalidator invalidator) {
        this.products = products;
        this.cache = cache;
        this.invalidator = invalidator;
    }

    @Transactional
    public Product create(String sku, String name, long priceCents) {
        ProductEntity saved = products.saveAndFlush(new ProductEntity(sku, name, priceCents));
        return saved.toModel();
    }

    public Product get(long id) {
        return cache.get(id).orElseGet(() -> {
            Product product = find(id).toModel();
            cache.put(product);
            return product;
        });
    }

    @Transactional
    public Product adjustStock(long id, int delta) {
        if (products.adjustStock(id, delta) == 0) {
            if (!products.existsById(id)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Product not found");
            }
            throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock for adjustment");
        }
        invalidator.invalidateAfterCommit(id);
        return find(id).toModel();
    }

    public ProductEntity find(long id) {
        return products.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
    }
}
