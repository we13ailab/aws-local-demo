package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.SnsProbeResponse;
import dev.we13ailab.flashsale.messaging.SnsProbeService;
import dev.we13ailab.flashsale.messaging.SqsProbeResponse;
import dev.we13ailab.flashsale.messaging.SqsProbeService;
import dev.we13ailab.flashsale.messaging.SqsRedriveResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Local Diagnostics", description = "Local-profile-only probes for Redis, SQS, SNS, and DLQ redrive")
@Profile("local")
@RestController
@RequestMapping("/dev/probes")
public class DevProbeController {
    private final StringRedisTemplate redis;
    private final SqsProbeService sqsProbes;
    private final SnsProbeService snsProbes;

    public DevProbeController(StringRedisTemplate redis, SqsProbeService sqsProbes,
                              SnsProbeService snsProbes) {
        this.redis = redis;
        this.sqsProbes = sqsProbes;
        this.snsProbes = snsProbes;
    }

    @Operation(summary = "Probe Redis",
            description = "Writes a short-lived key, reads it back, checks the TTL, and deletes it.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Redis write/read/TTL round trip succeeded"),
            @ApiResponse(responseCode = "503", description = "Redis unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/redis")
    public RedisProbeResponse redis() {
        String key = "flashsale:probe:" + UUID.randomUUID();
        try {
            redis.opsForValue().set(key, "ok", java.time.Duration.ofSeconds(30));
            String value = redis.opsForValue().get(key);
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            redis.delete(key);
            if (!"ok".equals(value) || ttl == null || ttl <= 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Redis probe failed");
            }
            return new RedisProbeResponse(true, ttl);
        } catch (ApiException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Redis unavailable");
        }
    }

    @Operation(summary = "Send an SQS probe message",
            description = """
                    Sends a tagged probe to `order-work`. The order worker records an idempotent receipt keyed by
                    the returned `correlationId`. With `fail=true` (query or JSON body) the worker rejects the
                    message on every receive, so SQS moves it to `order-work-dlq` after the configured max receive
                    count. Look up the outcome with `GET /dev/probes/sqs/{id}`.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Probe accepted by SQS"),
            @ApiResponse(responseCode = "503", description = "Messaging disabled or SQS unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/sqs")
    public SqsProbeResponse sqs(@RequestBody(required = false) SqsProbeRequest request,
                                @Parameter(description = "When true, simulate a repeatedly failing message")
                                @RequestParam(required = false) Boolean fail) {
        boolean shouldFail = Boolean.TRUE.equals(fail) || (request != null && request.fail());
        return sqsProbes.sendSqsProbe(shouldFail);
    }

    @Operation(summary = "Look up an SQS probe receipt",
            description = "Reports whether the order worker processed the probe correlation ID.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Probe status; received=false when not processed yet")
    })
    @GetMapping("/sqs/{id}")
    public SqsProbeResponse sqsStatus(
            @Parameter(description = "Probe correlation ID", example = "3f6c1f3e-...") @PathVariable String id) {
        return sqsProbes.lookup(id);
    }

    @Operation(summary = "Redrive the order-work DLQ",
            description = "Starts an SQS message move task from `order-work-dlq` back to `order-work`.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Move task started"),
            @ApiResponse(responseCode = "503", description = "Messaging disabled or SQS unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/sqs/redrive")
    public SqsRedriveResponse sqsRedrive() {
        return sqsProbes.redriveOrderWorkDlq();
    }

    @Operation(summary = "Publish an SNS probe event",
            description = """
                    Publishes a tagged `order.status.changed` event to the `order-events` topic. With raw fanout,
                    each subscribed consumer queue receives the event. Poll the timeline and notification workers
                    (or wait for the scheduled workers), then check `GET /dev/probes/sns/{id}`.
                    """)
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Probe event published to SNS"),
            @ApiResponse(responseCode = "503", description = "Messaging disabled or SNS unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/sns")
    public SnsProbeResponse sns(@RequestBody(required = false) SnsProbeRequest request) {
        return snsProbes.publishProbe(request == null ? null : request.orderId());
    }

    @Operation(summary = "Look up an SNS probe fanout outcome",
            description = "Reports whether the timeline worker projected the event and the notification worker sent email.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Probe fanout status")
    })
    @GetMapping("/sns/{id}")
    public SnsProbeResponse snsStatus(
            @Parameter(description = "Probe event ID", example = "3f6c1f3e-...") @PathVariable String id) {
        return snsProbes.lookup(id);
    }

    public record RedisProbeResponse(boolean ok, long ttlSeconds) {}

    public record SqsProbeRequest(boolean fail) {}

    public record SnsProbeRequest(String orderId) {}
}
