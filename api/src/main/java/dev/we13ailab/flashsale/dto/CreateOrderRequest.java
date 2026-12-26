package dev.we13ailab.flashsale.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateOrderRequest(@NotBlank @Size(max = 80) String customerId,
                                 @Min(1) long productId, @Min(1) int quantity) {}
