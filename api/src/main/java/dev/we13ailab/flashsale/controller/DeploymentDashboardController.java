package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.platform.DeploymentDashboardService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
@RequestMapping("/dev/dashboard/deployment")
public class DeploymentDashboardController {
    private final DeploymentDashboardService deployments;

    public DeploymentDashboardController(DeploymentDashboardService deployments) {
        this.deployments = deployments;
    }

    @GetMapping
    public DeploymentDashboardService.DeploymentOverview overview() {
        return deployments.overview();
    }
}
