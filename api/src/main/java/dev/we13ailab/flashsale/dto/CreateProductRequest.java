package dev.we13ailab.flashsale.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProductRequest(@NotBlank @Size(max = 80) String sku,
                                   @NotBlank @Size(max = 200) String name,
                                   @Min(0) long priceCents) {}
