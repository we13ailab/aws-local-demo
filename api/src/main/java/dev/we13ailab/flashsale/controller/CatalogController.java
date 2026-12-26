package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.dto.CreateProductRequest;
import dev.we13ailab.flashsale.dto.StockAdjustmentRequest;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.service.CatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Catalog & Inventory", description = "Products and stock adjustments in MySQL")
@RestController
@RequestMapping("/api")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @Operation(summary = "Create a product",
            description = "Creates a flash-sale product with initial stock of 0. SKU must be unique.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Product created"),
            @ApiResponse(responseCode = "400", description = "Validation failed",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "SKU already exists",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/products")
    public ResponseEntity<Product> create(@Valid @RequestBody CreateProductRequest request) {
        Product product = catalog.create(request.sku(), request.name(), request.priceCents());
        return ResponseEntity.created(URI.create("/api/products/" + product.id())).body(product);
    }

    @Operation(summary = "Get a product", description = "Returns a product and its current available quantity.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Product found"),
            @ApiResponse(responseCode = "404", description = "Product not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/products/{id}")
    public Product get(@Parameter(description = "Product identifier", example = "1") @PathVariable long id) {
        return catalog.get(id);
    }

    @Operation(summary = "Adjust inventory",
            description = "Adds or removes available stock using a signed delta. Stock cannot become negative.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Stock adjusted and product returned"),
            @ApiResponse(responseCode = "400", description = "Validation failed",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Product not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Adjustment would make stock negative",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/inventory/{id}/adjustments")
    public Product adjust(@Parameter(description = "Product identifier", example = "1") @PathVariable long id,
                          @Valid @RequestBody StockAdjustmentRequest request) {
        return catalog.adjustStock(id, request.delta());
    }
}
