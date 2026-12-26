package dev.we13ailab.flashsale.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record StockAdjustmentRequest(@Min(-1_000_000) @Max(1_000_000) int delta) {}
