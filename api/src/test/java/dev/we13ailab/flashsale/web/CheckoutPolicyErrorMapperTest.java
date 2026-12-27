package dev.we13ailab.flashsale.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.we13ailab.commerce.checkout.CheckoutFailure;
import dev.we13ailab.commerce.checkout.CheckoutRejectedException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CheckoutPolicyErrorMapperTest {
    @Test
    void mapsInvalidCommerceInputToBadRequest() {
        var rejection = new CheckoutRejectedException(CheckoutFailure.INVALID_REQUEST, "Invalid quantity");

        var apiError = CheckoutPolicyErrorMapper.toApiException(rejection);

        assertEquals(HttpStatus.BAD_REQUEST, apiError.status());
        assertEquals("Invalid quantity", apiError.getMessage());
    }

    @Test
    void mapsWorkflowPolicyRejectionsToConflict() {
        var rejection = new CheckoutRejectedException(CheckoutFailure.POLICY_REJECTED, "Sale has ended");

        var apiError = CheckoutPolicyErrorMapper.toApiException(rejection);

        assertEquals(HttpStatus.CONFLICT, apiError.status());
        assertEquals("Sale has ended", apiError.getMessage());
    }
}
