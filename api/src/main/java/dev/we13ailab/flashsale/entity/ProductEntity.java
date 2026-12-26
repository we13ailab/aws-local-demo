package dev.we13ailab.flashsale.entity;

import dev.we13ailab.flashsale.model.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "products")
public class ProductEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 80)
    private String sku;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "price_cents", nullable = false)
    private long priceCents;

    @Column(name = "available_qty", nullable = false)
    private int availableQuantity;

    protected ProductEntity() {
    }

    public ProductEntity(String sku, String name, long priceCents) {
        this.sku = sku;
        this.name = name;
        this.priceCents = priceCents;
        this.availableQuantity = 0;
    }

    public long getId() {
        return id;
    }

    public long getPriceCents() {
        return priceCents;
    }

    public Product toModel() {
        return new Product(id, sku, name, priceCents, availableQuantity);
    }
}
