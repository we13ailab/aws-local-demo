package dev.we13ailab.flashsale.cache;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class ProductCacheInvalidator {
    private final ProductCache cache;

    public ProductCacheInvalidator(ProductCache cache) {
        this.cache = cache;
    }

    public void invalidateAfterCommit(long productId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cache.evict(productId);
                }
            });
            return;
        }
        cache.evict(productId);
    }
}
