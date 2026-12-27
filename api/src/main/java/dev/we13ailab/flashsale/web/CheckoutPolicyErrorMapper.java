package dev.we13ailab.flashsale.web;

import dev.we13ailab.commerce.checkout.CheckoutFailure;
import dev.we13ailab.commerce.checkout.CheckoutRejectedException;
import dev.we13ailab.flashsale.exception.ApiException;
import org.springframework.http.HttpStatus;

public final class CheckoutPolicyErrorMapper {
    private CheckoutPolicyErrorMapper() {
    }

    public static ApiException toApiException(CheckoutRejectedException rejection) {
        HttpStatus status = rejection.failure() == CheckoutFailure.INVALID_REQUEST
                ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT;
        return new ApiException(status, rejection.getMessage());
    }
}
