package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.dto.CreateOrderRequest;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@Tag(name = "Orders", description = "Idempotent order placement, lookup, and cancellation")
@SecurityRequirement(name = "CognitoBearer")
@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @Operation(summary = "Place an order",
            description = """
                    Reserves stock, persists the order as `PLACED`, and writes an `order.placed` outbox row in one
                    MySQL transaction. The `Idempotency-Key` header (1-100 characters) makes retries safe: the first
                    request returns `201 Created`, a replay with the same key returns `200 OK` and the same order.
                    When messaging is enabled the outbox is published to SQS `order-work` for asynchronous confirmation.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Order created"),
            @ApiResponse(responseCode = "200", description = "Idempotent replay returned the existing order"),
            @ApiResponse(responseCode = "400", description = "Validation failed or missing/invalid Idempotency-Key",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Product not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Insufficient stock or idempotency conflict",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "429", description = "Local Redis-backed rate limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping
    public ResponseEntity<Order> create(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "Unique key for safe retries", example = "checkout-1001")
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreateOrderRequest request) {
        if (key.isBlank() || key.length() > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key must contain 1 to 100 characters");
        if (jwt != null && !jwt.getSubject().equals(request.customerId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Customer ID must match the authenticated user");
        }
        String customerId = jwt == null ? request.customerId() : jwt.getSubject();
        OrderService.CreateResult result = orders.create(customerId, request.productId(),
                request.quantity(), key);
        if (!result.created()) return ResponseEntity.ok(result.order());
        return ResponseEntity.created(URI.create("/api/orders/" + result.order().id())).body(result.order());
    }

    @Operation(summary = "Get an order", description = "Returns an order with its current status.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order found"),
            @ApiResponse(responseCode = "404", description = "Order not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/{id}")
    public Order get(@AuthenticationPrincipal Jwt jwt,
                     @Parameter(description = "Order identifier", example = "ord-123") @PathVariable String id) {
        return jwt == null ? orders.get(id) : orders.getForCustomer(id, jwt.getSubject());
    }

    @Operation(summary = "Cancel an order",
            description = "Transitions a `PLACED` or `CONFIRMED` order to `CANCELLED`. Already cancelled orders are rejected.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order cancelled"),
            @ApiResponse(responseCode = "404", description = "Order not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "409", description = "Order is already cancelled",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/{id}/cancel")
    public Order cancel(@AuthenticationPrincipal Jwt jwt,
                        @Parameter(description = "Order identifier", example = "ord-123") @PathVariable String id) {
        return jwt == null ? orders.cancel(id) : orders.cancelForCustomer(id, jwt.getSubject());
    }
}
