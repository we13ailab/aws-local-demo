package dev.we13ailab.flashsale.controller;

import jakarta.validation.Valid;
import dev.we13ailab.flashsale.dto.CreateProductRequest;
import dev.we13ailab.flashsale.dto.StockAdjustmentRequest;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.service.CatalogService;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping("/products")
    public ResponseEntity<Product> create(@Valid @RequestBody CreateProductRequest request) {
        Product product = catalog.create(request.sku(), request.name(), request.priceCents());
        return ResponseEntity.created(URI.create("/api/products/" + product.id())).body(product);
    }

    @GetMapping("/products/{id}")
    public Product get(@PathVariable long id) {
        return catalog.get(id);
    }

    @PostMapping("/inventory/{id}/adjustments")
    public Product adjust(@PathVariable long id, @Valid @RequestBody StockAdjustmentRequest request) {
        return catalog.adjustStock(id, request.delta());
    }
}
