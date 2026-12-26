package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.AwsProperties;
import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import dev.we13ailab.flashsale.service.SesMailer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.ses.model.ListIdentitiesResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class SesDemoService {
    private final SesClient ses;
    private final AwsProperties aws;
    private final MessagingProperties props;
    private final AwsResilience resilience;
    private final SesMailer mailer;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    public SesDemoService(SesClient ses, AwsProperties aws, MessagingProperties props,
                          AwsResilience resilience, SesMailer mailer, ObjectMapper json) {
        this.ses = ses;
        this.aws = aws;
        this.props = props;
        this.resilience = resilience;
        this.mailer = mailer;
        this.json = json;
    }

    public SesOverview inspect() {
        List<String> identities = verifiedIdentities();
        return new SesOverview(
                props.ses().fromAddress(),
                props.ses().toAddress(),
                identities,
                capturedEmails());
    }

    public List<CapturedEmail> capturedEmails() {
        String endpoint = aws.hasEndpointOverride() && aws.endpoint() != null
                ? aws.endpoint() : "http://localhost:4566";
        String base = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/_aws/ses"))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return List.of();
            }
            return parseCaptured(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception unavailable) {
            return List.of();
        }
    }

    private List<CapturedEmail> parseCaptured(String body) {
        JsonNode root = json.readTree(body);
        JsonNode messages = root.get("messages");
        if (messages == null || !messages.isArray()) {
            return List.of();
        }
        List<CapturedEmail> emails = new ArrayList<>();
        for (JsonNode message : messages) {
            JsonNode destination = message.get("Destination");
            List<String> recipients = new ArrayList<>();
            if (destination != null) {
                JsonNode addresses = destination.get("ToAddresses");
                if (addresses != null && addresses.isArray()) {
                    for (JsonNode address : addresses) {
                        if (address != null && !address.isNull()) {
                            recipients.add(address.asString());
                        }
                    }
                }
            }
            JsonNode bodyNode = message.get("Body");
            String textBody = bodyNode == null ? null : text(bodyNode, "text_part");
            String htmlBody = bodyNode == null ? null : text(bodyNode, "html_part");
            String timestamp = text(message, "Timestamp");
            Instant sentAt = null;
            if (timestamp != null) {
                try {
                    sentAt = Instant.parse(timestamp);
                } catch (RuntimeException ignored) {
                    // Keep the message even if an emulator uses a non-ISO timestamp.
                }
            }
            emails.add(new CapturedEmail(
                    text(message, "Id"),
                    text(message, "Region"),
                    text(message, "Source"),
                    List.copyOf(recipients),
                    text(message, "Subject"),
                    textBody,
                    htmlBody,
                    sentAt));
        }
        emails.sort(Comparator.comparing(CapturedEmail::timestamp,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return emails;
    }

    public DemoActionResult sendProbe(SesProbeRequest request) {
        String to = request != null && request.toAddress() != null
                && !request.toAddress().isBlank()
                ? request.toAddress().trim() : props.ses().toAddress();
        String subject = request != null && request.subject() != null
                && !request.subject().isBlank()
                ? request.subject().trim() : "Flashsale local SES probe";
        String body = request != null && request.message() != null
                && !request.message().isBlank()
                ? request.message().trim()
                : "Hello from the local AWS dashboard at " + Instant.now() + ".";
        if (to.length() > 254 || subject.length() > 200 || body.length() > 5000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SES test email fields are too long");
        }
        long start = System.nanoTime();
        String messageId;
        try {
            messageId = mailer.send(to, subject, body);
        } catch (IllegalStateException unavailable) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SES unavailable");
        }
        SesProbeResponse response = new SesProbeResponse(messageId,
                props.ses().fromAddress(), to, subject, body);
        long durationMs = Math.max(0, (System.nanoTime() - start) / 1_000_000);
        return new DemoActionResult(true, "Test email sent through SES",
                List.of(new DemoStep("SendEmail via SES", "ok",
                        "Message accepted for " + to, durationMs, response)),
                response);
    }

    private List<String> verifiedIdentities() {
        ListIdentitiesResponse response = resilience.execute("ses", "list identities", () ->
                ses.listIdentities(), () -> null);
        if (response == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SES unavailable");
        }
        return response.identities();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asString();
    }

    public record CapturedEmail(String id, String region, String source, List<String> destinations,
                                String subject, String textBody, String htmlBody, Instant timestamp) {}

    public record SesOverview(String fromAddress, String toAddress, List<String> verifiedIdentities,
                              List<CapturedEmail> capturedEmails) {}

    public record SesProbeRequest(String toAddress, String subject, String message) {}

    public record SesProbeResponse(String messageId, String from, String to, String subject, String body) {}
}
