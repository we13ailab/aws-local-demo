package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.platform.PlatformOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Local Dashboard", description = "Local-profile-only backend for the interactive AWS dashboard at /dashboard")
@Profile("local")
@RestController
@RequestMapping("/dev/dashboard")
public class PlatformDashboardController {
    private final PlatformOverviewService platform;

    public PlatformDashboardController(PlatformOverviewService platform) {
        this.platform = platform;
    }

    @Operation(summary = "Inspect secure platform services",
            description = "Returns RDS MySQL endpoint metadata, secret read status (never values), "
                    + "SSM parameters, KMS key metadata, STS caller identity, and IAM workload role summaries.")
    @GetMapping("/platform")
    public PlatformOverviewService.PlatformOverview platform() {
        return platform.overview();
    }
}
