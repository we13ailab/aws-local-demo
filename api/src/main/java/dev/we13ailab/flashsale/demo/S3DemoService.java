package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.OrderInvoice;
import dev.we13ailab.flashsale.model.OrderInvoiceUrl;
import dev.we13ailab.flashsale.service.InvoiceService;
import dev.we13ailab.flashsale.storage.S3DocumentStorage;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class S3DemoService {
    private final S3DocumentStorage storage;
    private final MessagingProperties props;
    private final InvoiceService invoices;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;

    public S3DemoService(S3DocumentStorage storage, MessagingProperties props,
                         InvoiceService invoices, ObjectMapper json,
                         DemoActivityRecorder activity) {
        this.storage = storage;
        this.props = props;
        this.invoices = invoices;
        this.json = json;
        this.activity = activity;
    }

    public S3Overview inspect() {
        String bucket = props.s3().invoicesBucket();
        List<S3DocumentStorage.S3ObjectView> objects = storage.list(100);
        return new S3Overview(bucket, objects.size(), props.s3().presignTtl().toSeconds(), objects);
    }

    public DemoActionResult uploadProbe() {
        String key = "probes/probe-" + UUID.randomUUID() + ".json";
        long start = System.nanoTime();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("probe", true);
        payload.put("service", "s3");
        payload.put("generatedAt", Instant.now().toString());
        String content = json.writeValueAsString(payload);
        storage.put(key, content, "application/json");
        String url = storage.presignedGetUrl(key);
        long durationMs = elapsedMs(start);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("bucket", props.s3().invoicesBucket());
        details.put("objectKey", key);
        details.put("sizeBytes", content.length());
        activity.record("s3", "upload probe object", "ok",
                "Probe object stored in S3 and presigned", details);
        Map<String, Object> data = new LinkedHashMap<>(details);
        data.put("presignedUrl", url);
        return new DemoActionResult(true, "Probe object uploaded and presigned",
                List.of(new DemoStep("PutObject " + key, "ok",
                        "Stored in bucket " + props.s3().invoicesBucket(), durationMs, details)),
                data);
    }

    public DemoActionResult createInvoice(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "orderId is required");
        }
        long start = System.nanoTime();
        OrderInvoice invoice = invoices.create(orderId.trim());
        OrderInvoiceUrl url = invoices.invoiceUrl(orderId.trim());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("invoice", invoice);
        data.put("invoiceUrl", url);
        return new DemoActionResult(true, "Invoice stored in S3 with presigned URL",
                List.of(new DemoStep("Create invoice " + orderId.trim(), "ok",
                        "Object key " + invoice.objectKey(), elapsedMs(start), data)),
                data);
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }

    public record S3Overview(String bucket, int objectCount, long presignTtlSeconds,
                             List<S3DocumentStorage.S3ObjectView> objects) {}
}
