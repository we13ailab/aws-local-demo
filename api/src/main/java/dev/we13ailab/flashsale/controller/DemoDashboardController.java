package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.demo.DemoActionResult;
import dev.we13ailab.flashsale.demo.DemoActivity;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.demo.DemoJourneyService;
import dev.we13ailab.flashsale.demo.DemoOverview;
import dev.we13ailab.flashsale.demo.DemoOverviewService;
import dev.we13ailab.flashsale.demo.DemoWorkerService;
import dev.we13ailab.flashsale.demo.DynamoDbDemoService;
import dev.we13ailab.flashsale.demo.S3DemoService;
import dev.we13ailab.flashsale.demo.SesDemoService;
import dev.we13ailab.flashsale.demo.SnsDemoService;
import dev.we13ailab.flashsale.demo.SqsDemoService;
import dev.we13ailab.flashsale.model.TimelineEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Local Dashboard", description = "Local-profile-only backend for the interactive AWS dashboard at /dashboard")
@Profile("local")
@RestController
@RequestMapping("/dev/dashboard")
public class DemoDashboardController {
    private final DemoOverviewService overview;
    private final DemoActivityRecorder activity;
    private final SqsDemoService sqs;
    private final SnsDemoService sns;
    private final DynamoDbDemoService dynamodb;
    private final S3DemoService s3;
    private final SesDemoService ses;
    private final DemoWorkerService workers;
    private final DemoJourneyService journey;

    public DemoDashboardController(DemoOverviewService overview, DemoActivityRecorder activity,
                                   SqsDemoService sqs, SnsDemoService sns,
                                   DynamoDbDemoService dynamodb, S3DemoService s3,
                                   SesDemoService ses, DemoWorkerService workers,
                                   DemoJourneyService journey) {
        this.overview = overview;
        this.activity = activity;
        this.sqs = sqs;
        this.sns = sns;
        this.dynamodb = dynamodb;
        this.s3 = s3;
        this.ses = ses;
        this.workers = workers;
        this.journey = journey;
    }

    @Operation(summary = "Dashboard overview",
            description = "Profile-safe environment summary, MySQL counts, recent orders, and configured service metadata.")
    @GetMapping("/overview")
    public DemoOverview overview() {
        return overview.overview();
    }

    @Operation(summary = "Recent behind-the-scenes activity",
            description = "Newest-first in-memory activity feed recorded by AWS calls, workers, outbox, and probes.")
    @GetMapping("/activity")
    public List<DemoActivity> activity(
            @Parameter(description = "Maximum entries to return (1-250)") @RequestParam(defaultValue = "60") int limit) {
        return activity.recent(limit);
    }

    @Operation(summary = "Clear the activity feed")
    @DeleteMapping("/activity")
    public ResponseEntity<Void> clearActivity() {
        activity.clear();
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Inspect SQS queues",
            description = "Returns live queue attributes including depths, visibility timeout, redrive policy, and access policy.")
    @GetMapping("/sqs")
    public SqsDemoService.SqsOverview sqs() {
        return sqs.inspect();
    }

    @Operation(summary = "Inspect SNS topic and subscriptions",
            description = "Lists subscriptions for the order-events topic and their raw message delivery setting.")
    @GetMapping("/sns")
    public SnsDemoService.SnsOverview sns() {
        return sns.inspect();
    }

    @Operation(summary = "Inspect DynamoDB timeline table",
            description = "Describes the table and returns the latest scanned timeline items.")
    @GetMapping("/dynamodb")
    public DynamoDbDemoService.DynamoDbOverview dynamodb() {
        return dynamodb.inspect();
    }

    @Operation(summary = "Query a DynamoDB order timeline")
    @GetMapping("/dynamodb/timeline")
    public List<TimelineEntry> timeline(@Parameter(description = "Order ID to query") @RequestParam String orderId) {
        return dynamodb.timeline(orderId);
    }

    @Operation(summary = "Write a DynamoDB probe item",
            description = "Calls PutItem directly with a demo event so the table can be tested without placing an order.")
    @PostMapping("/dynamodb/probe")
    public DemoActionResult dynamodbProbe(@RequestBody(required = false) DynamoProbeRequest request) {
        return dynamodb.writeProbe(request == null ? null : request.orderId());
    }

    @Operation(summary = "Inspect S3 invoice bucket",
            description = "Lists stored objects and includes short-lived presigned GET URLs.")
    @GetMapping("/s3")
    public S3DemoService.S3Overview s3() {
        return s3.inspect();
    }

    @Operation(summary = "Upload an S3 probe object",
            description = "Stores a small JSON probe under probes/ and returns a presigned URL.")
    @PostMapping("/s3/probe")
    public DemoActionResult s3Probe() {
        return s3.uploadProbe();
    }

    @Operation(summary = "Create an invoice from the dashboard",
            description = "Delegates to InvoiceService: renders invoice JSON, uploads it to S3, persists the reference, and presigns a URL.")
    @PostMapping("/s3/invoice")
    public DemoActionResult createInvoice(@RequestBody InvoiceRequest request) {
        return s3.createInvoice(request.orderId());
    }

    @Operation(summary = "Inspect SES configuration and captured emails",
            description = "Lists verified identities and parses messages captured by the local emulator at /_aws/ses.")
    @GetMapping("/ses")
    public SesDemoService.SesOverview ses() {
        return ses.inspect();
    }

    @Operation(summary = "Send an SES test email",
            description = "Sends a message through SES to the supplied recipient or the configured default address.")
    @PostMapping("/ses/probe")
    public DemoActionResult sesProbe(@RequestBody(required = false) SesDemoService.SesProbeRequest request) {
        return ses.sendProbe(request);
    }

    @Operation(summary = "Publish pending outbox events now",
            description = "Calls the OutboxPublisher batch once for on-demand demos.")
    @PostMapping("/workers/outbox")
    public DemoActionResult publishOutbox() {
        return workers.publishOutbox();
    }

    @Operation(summary = "Poll the order worker once",
            description = "Receives and processes available order-work messages, confirming PLACED orders.")
    @PostMapping("/workers/order")
    public DemoActionResult pollOrderWorker() {
        return workers.pollOrderWork();
    }

    @Operation(summary = "Poll the timeline worker once",
            description = "Receives SNS fanout messages and projects them into DynamoDB.")
    @PostMapping("/workers/timeline")
    public DemoActionResult pollTimelineWorker() {
        return workers.pollTimelineWork();
    }

    @Operation(summary = "Poll the notification worker once",
            description = "Receives SNS fanout messages and sends order status emails through SES.")
    @PostMapping("/workers/notification")
    public DemoActionResult pollNotificationWorker() {
        return workers.pollNotificationWork();
    }

    @Operation(summary = "Run a full demo order journey",
            description = """
                    Creates a product and stock, places an order, publishes the outbox, polls the order, timeline,
                    and notification workers, and creates an S3 invoice. Returns every behind-the-scenes step,
                    the resulting DynamoDB timeline, the invoice plus presigned URL, and captured SES emails.
                    """)
    @PostMapping("/journey")
    public DemoJourneyService.DemoJourneyResult runJourney(
            @RequestBody(required = false) DemoJourneyService.DemoJourneyRequest request) {
        return journey.run(request);
    }

    public record DynamoProbeRequest(String orderId) {}

    public record InvoiceRequest(String orderId) {}
}
