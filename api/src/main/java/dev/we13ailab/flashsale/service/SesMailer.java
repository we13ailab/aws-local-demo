package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.messaging.StatusEventMessage;
import dev.we13ailab.flashsale.platform.PlatformSettingsService;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.ses.model.SendEmailRequest;
import software.amazon.awssdk.services.ses.model.SendEmailResponse;

@Component
public class SesMailer {
    private final SesClient ses;
    private final MessagingProperties props;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;
    private final PlatformSettingsService settings;

    public SesMailer(SesClient ses, MessagingProperties props, AwsResilience resilience,
                     DemoActivityRecorder activity, PlatformSettingsService settings) {
        this.ses = ses;
        this.props = props;
        this.resilience = resilience;
        this.activity = activity;
        this.settings = settings;
    }

    public void send(StatusEventMessage event) {
        String subject = settings.notificationSubjectTemplate()
                .replace("{status}", event.status())
                .replace("{orderId}", event.orderId());
        String body = "Order " + event.orderId() + " status is " + event.status()
                + ". Event ID: " + event.eventId();
        send(props.ses().toAddress(), subject, body);
    }

    public String send(String toAddress, String subject, String body) {
        String fromAddress = props.ses().fromAddress();
        SendEmailResponse response = resilience.execute("ses", "send order email", () -> {
            return ses.sendEmail(SendEmailRequest.builder()
                    .source(fromAddress)
                    .destination(destination -> destination.toAddresses(toAddress))
                    .message(message -> message
                            .subject(subjectPart -> subjectPart.data(subject))
                            .body(bodyContent -> bodyContent.text(text -> text.data(body))))
                    .build());
        }, () -> null);
        if (response == null) {
            throw new IllegalStateException("SES unavailable");
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", fromAddress);
        details.put("to", toAddress);
        details.put("subject", subject);
        details.put("messageId", response.messageId());
        activity.success("ses", "send email", "Email submitted to SES", details);
        return response.messageId();
    }
}
