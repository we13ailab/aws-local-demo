package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.rds.RdsClient;
import software.amazon.awssdk.services.rds.model.CreateDbInstanceRequest;
import software.amazon.awssdk.services.rds.model.DBInstance;
import software.amazon.awssdk.services.rds.model.DbInstanceNotFoundException;
import software.amazon.awssdk.services.rds.model.DescribeDbInstancesRequest;
import software.amazon.awssdk.services.rds.model.RdsException;

@Service
public class RdsProvisioningService {
    private static final Logger log = LoggerFactory.getLogger(RdsProvisioningService.class);
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(1);
    private final RdsClient rds;
    private final PlatformProperties props;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public RdsProvisioningService(RdsClient rds, PlatformProperties props,
                                  AwsResilience resilience, DemoActivityRecorder activity) {
        this.rds = rds;
        this.props = props;
        this.resilience = resilience;
        this.activity = activity;
    }

    public RdsInfo ensureInstance(String masterUsername, String masterPassword) {
        PlatformProperties.Rds config = props.rds();
        String identifier = config.instanceIdentifier();
        int timeoutSeconds = Math.max(30, config.startupTimeoutSeconds());
        long deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos();
        boolean createRequested = false;
        RdsException lastError = null;
        while (System.nanoTime() < deadline) {
            try {
                DBInstance instance = resilience.executeRequired("rds", "describe db instance " + identifier,
                        () -> findInstance(identifier));
                if (instance != null) {
                    String status = instance.dbInstanceStatus();
                    if ("available".equalsIgnoreCase(status)) {
                        RdsInfo info = toInfo(instance, true);
                        if (info.endpointAddress() == null || info.endpointPort() == null) {
                            throw new IllegalStateException("RDS instance is available without an endpoint: " + identifier);
                        }
                        Map<String, Object> details = new LinkedHashMap<>();
                        details.put("instanceIdentifier", identifier);
                        details.put("status", status);
                        details.put("engine", info.engine());
                        details.put("endpointAddress", info.endpointAddress());
                        details.put("endpointPort", info.endpointPort());
                        details.put("databaseName", info.databaseName());
                        log.atInfo().addKeyValue("instanceIdentifier", identifier)
                                .addKeyValue("endpoint", info.endpointAddress() + ":" + info.endpointPort())
                                .log("Floci RDS MySQL instance available");
                        activity.success("rds", "ensure db instance",
                                "Floci RDS MySQL instance is available", details);
                        return info;
                    }
                    if ("failed".equalsIgnoreCase(status) || "deleting".equalsIgnoreCase(status)
                            || "incompatible-network".equalsIgnoreCase(status)) {
                        throw new IllegalStateException("RDS instance entered " + status + " state: " + identifier);
                    }
                    log.atDebug().addKeyValue("instanceIdentifier", identifier)
                            .addKeyValue("status", status).log("Waiting for RDS instance to become available");
                } else if (!createRequested) {
                    resilience.executeRequired("rds", "create db instance " + identifier, () -> {
                        createInstance(identifier, config, masterUsername, masterPassword);
                        return true;
                    });
                    createRequested = true;
                }
            } catch (DbInstanceNotFoundException missing) {
                if (!createRequested) {
                    resilience.executeRequired("rds", "create db instance " + identifier, () -> {
                        createInstance(identifier, config, masterUsername, masterPassword);
                        return true;
                    });
                    createRequested = true;
                }
            } catch (RdsException error) {
                if (error.statusCode() >= 400 && error.statusCode() < 500) {
                    throw error;
                }
                lastError = error;
            } catch (SdkException error) {
                log.atDebug().setCause(error).log("Waiting for local AWS endpoint before provisioning RDS");
                lastError = null;
            }
            sleep();
        }
        throw new IllegalStateException("Timed out waiting for RDS instance " + identifier
                + " after " + timeoutSeconds + " seconds", lastError);
    }

    public RdsInfo describe() {
        String identifier = props.rds().instanceIdentifier();
        RdsInfo info = resilience.execute("rds", "describe db instance " + identifier, () -> {
            DBInstance instance = findInstance(identifier);
            return instance == null ? unavailable(identifier) : toInfo(instance,
                    "available".equalsIgnoreCase(instance.dbInstanceStatus()));
        }, () -> unavailable(identifier));
        return info == null ? unavailable(identifier) : info;
    }

    public boolean instanceExists() {
        return describe().available();
    }

    private DBInstance findInstance(String identifier) {
        try {
            var response = rds.describeDBInstances(DescribeDbInstancesRequest.builder()
                    .dbInstanceIdentifier(identifier)
                    .build());
            return response.dbInstances().isEmpty() ? null : response.dbInstances().get(0);
        } catch (DbInstanceNotFoundException missing) {
            return null;
        }
    }

    private void createInstance(String identifier, PlatformProperties.Rds config,
                                String masterUsername, String masterPassword) {
        if (masterUsername == null || masterUsername.isBlank()
                || masterPassword == null || masterPassword.isBlank()) {
            throw new IllegalStateException("RDS master credentials are not configured");
        }
        try {
            CreateDbInstanceRequest.Builder request = CreateDbInstanceRequest.builder()
                    .dbInstanceIdentifier(identifier)
                    .dbInstanceClass(config.instanceClass())
                    .engine(config.engine())
                    .masterUsername(masterUsername)
                    .masterUserPassword(masterPassword)
                    .allocatedStorage(config.allocatedStorageGb());
            if (config.databaseName() != null && !config.databaseName().isBlank()) {
                request.dbName(config.databaseName());
            }
            rds.createDBInstance(request.build());
            log.atInfo().addKeyValue("instanceIdentifier", identifier)
                    .addKeyValue("engine", config.engine())
                    .log("Requested Floci RDS MySQL instance creation");
        } catch (RdsException error) {
            String code = error.awsErrorDetails() == null ? null : error.awsErrorDetails().errorCode();
            if ("DBInstanceAlreadyExists".equalsIgnoreCase(code)) {
                return;
            }
            throw error;
        }
    }

    private RdsInfo toInfo(DBInstance instance, boolean available) {
        var endpoint = instance.endpoint();
        Integer port = endpoint == null ? null : endpoint.port();
        return new RdsInfo(
                available,
                instance.dbInstanceIdentifier(),
                instance.dbInstanceStatus(),
                instance.engine(),
                instance.engineVersion(),
                instance.dbInstanceClass(),
                endpoint == null ? null : endpoint.address(),
                port,
                instance.dbName(),
                props.rds().managed());
    }

    private RdsInfo unavailable(String identifier) {
        return new RdsInfo(false, identifier, "unavailable", null, null, null,
                null, null, props.rds().databaseName(), props.rds().managed());
    }

    private static void sleep() {
        try {
            Thread.sleep(POLL_INTERVAL.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for RDS instance", interrupted);
        }
    }

    public record RdsInfo(boolean available, String instanceIdentifier, String status, String engine,
                          String engineVersion, String instanceClass, String endpointAddress,
                          Integer endpointPort, String databaseName, boolean managed) {
    }
}
