package dev.we13ailab.flashsale.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
    public ResponseEntity<Product> create(@Valid @RequestBody CreateProduct request) {
        Product product = catalog.create(request.sku(), request.name(), request.priceCents());
        return ResponseEntity.created(URI.create("/api/products/" + product.id())).body(product);
    }

    @GetMapping("/products/{id}")
    public Product get(@PathVariable long id) {
        return catalog.get(id);
    }

    @PostMapping("/inventory/{id}/adjustments")
    public Product adjust(@PathVariable long id, @Valid @RequestBody StockAdjustment request) {
        return catalog.adjustStock(id, request.delta());
    }

    public record CreateProduct(@NotBlank @Size(max = 80) String sku,
                                @NotBlank @Size(max = 200) String name,
                                @Min(0) long priceCents) {}

    public record StockAdjustment(@Min(-1_000_000) @Max(1_000_000) int delta) {}
}
