package dev.we13ailab.flashsale.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import dev.we13ailab.flashsale.web.ApiException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping
    public ResponseEntity<Order> create(@RequestHeader("Idempotency-Key") String key,
                                        @Valid @RequestBody CreateOrder request) {
        if (key.isBlank() || key.length() > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key must contain 1 to 100 characters");
        OrderService.CreateResult result = orders.create(request.customerId(), request.productId(),
                request.quantity(), key);
        if (!result.created()) return ResponseEntity.ok(result.order());
        return ResponseEntity.created(URI.create("/api/orders/" + result.order().id())).body(result.order());
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable String id) {
        return orders.get(id);
    }

    @PostMapping("/{id}/cancel")
    public Order cancel(@PathVariable String id) {
        return orders.cancel(id);
    }

    public record CreateOrder(@NotBlank @Size(max = 80) String customerId,
                              @Min(1) long productId, @Min(1) int quantity) {}
}
