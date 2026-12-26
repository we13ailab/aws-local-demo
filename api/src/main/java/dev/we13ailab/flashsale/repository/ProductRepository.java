package dev.we13ailab.flashsale.repository;

import dev.we13ailab.flashsale.entity.ProductEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<ProductEntity, Long> {
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProductEntity product set product.availableQuantity = product.availableQuantity + :delta " +
            "where product.id = :id and product.availableQuantity + :delta >= 0")
    int adjustStock(@Param("id") long id, @Param("delta") int delta);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProductEntity product set product.availableQuantity = product.availableQuantity - :quantity " +
            "where product.id = :id and product.availableQuantity >= :quantity")
    int reserve(@Param("id") long id, @Param("quantity") int quantity);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ProductEntity product set product.availableQuantity = product.availableQuantity + :quantity " +
            "where product.id = :id")
    int release(@Param("id") long id, @Param("quantity") int quantity);
}
