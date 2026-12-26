package dev.we13ailab.flashsale.demo;

import java.util.List;

public record DemoOverview(String application, List<String> activeProfiles, String region,
                           String awsEndpoint, String publicEndpoint, String accountId,
                           boolean messagingEnabled, boolean schedulingEnabled,
                           boolean provisioningEnabled, boolean redisEnabled,
                           Counts counts, List<dev.we13ailab.flashsale.model.Order> recentOrders,
                           List<ServiceInfo> services, Links links) {
    public record Counts(long products, long orders, long outboxPending, long outboxPublished,
                         long workerReceipts, long timelineReceipts, long emailReceipts,
                         long probeReceipts, long invoices) {
    }

    public record ServiceInfo(String id, String name, String phase, String description,
                              String resource, java.util.Map<String, String> settings) {
    }

    public record Links(String dashboard, String swaggerUi, String openApi, String health,
                        String flociConsole) {
    }
}
