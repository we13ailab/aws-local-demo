package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.platform.CloudWatchLogsProbeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Local CloudWatch Diagnostics", description = "Writes a structured diagnostic event to Floci CloudWatch Logs")
@Profile("local")
@RestController
@RequestMapping("/dev/probes/cloudwatch")
public class CloudWatchProbeController {
    private final CloudWatchLogsProbeService cloudWatch;

    public CloudWatchProbeController(CloudWatchLogsProbeService cloudWatch) {
        this.cloudWatch = cloudWatch;
    }

    @Operation(summary = "Write a structured CloudWatch Logs probe event")
    @PostMapping
    public CloudWatchLogsProbeService.ProbeResponse probe() {
        return cloudWatch.writeProbe();
    }
}
