package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.model.OrderInvoice;
import dev.we13ailab.flashsale.model.OrderInvoiceUrl;
import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.service.InvoiceService;
import dev.we13ailab.flashsale.service.OrderTimelineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Order Fulfillment", description = "DynamoDB timeline projections and S3 invoice documents")
@SecurityRequirement(name = "CognitoBearer")
@RestController
@RequestMapping("/api/orders")
public class OrderFulfillmentController {
    private final OrderTimelineService timeline;
    private final InvoiceService invoices;

    public OrderFulfillmentController(OrderTimelineService timeline, InvoiceService invoices) {
        this.timeline = timeline;
        this.invoices = invoices;
    }

    @Operation(summary = "Get the order timeline",
            description = """
                    Reads the order's projected status events from the DynamoDB `order-timeline` table, sorted by
                    `eventKey` (occurredAtMillis + eventId). SNS fanout to `timeline-work` populates these entries.
                    Returns an empty list when the order has no projected events yet.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Timeline entries (possibly empty)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = TimelineEntry.class)))),
            @ApiResponse(responseCode = "403", description = "Order belongs to another customer",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Order not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Timeline storage unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/{id}/timeline")
    public List<TimelineEntry> timeline(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "Order identifier", example = "ord-123") @PathVariable String id) {
        return jwt == null ? timeline.timeline(id) : timeline.timelineForCustomer(id, jwt.getSubject());
    }

    @Operation(summary = "Create an order invoice",
            description = """
                    Renders a JSON invoice document, uploads it to the private S3 invoices bucket under
                    `invoices/{orderId}.json`, and persists the object reference in MySQL. Returns the existing
                    invoice if one was already created for the order.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Invoice stored in S3 and recorded in MySQL"),
            @ApiResponse(responseCode = "403", description = "Order belongs to another customer",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Order not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Object storage unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/{id}/invoice")
    public ResponseEntity<OrderInvoice> createInvoice(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "Order identifier", example = "ord-123") @PathVariable String id) {
        OrderInvoice invoice = jwt == null ? invoices.create(id) : invoices.createForCustomer(id, jwt.getSubject());
        return ResponseEntity.created(URI.create("/api/orders/" + id + "/invoice-url")).body(invoice);
    }

    @Operation(summary = "Get a presigned invoice URL",
            description = """
                    Returns a short-lived presigned GET URL for the order's S3 invoice object. The invoice must
                    already have been created with `POST /api/orders/{id}/invoice`.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Invoice object key and presigned URL"),
            @ApiResponse(responseCode = "403", description = "Order belongs to another customer",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Order or invoice not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "503", description = "Object storage or presigner unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetMapping("/{id}/invoice-url")
    public OrderInvoiceUrl invoiceUrl(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "Order identifier", example = "ord-123") @PathVariable String id) {
        return jwt == null ? invoices.invoiceUrl(id) : invoices.invoiceUrlForCustomer(id, jwt.getSubject());
    }
}
