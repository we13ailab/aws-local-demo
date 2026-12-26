package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.platform.RdsProvisioningService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:phase5-floci;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "app.messaging.enabled=false",
        "app.messaging.provision-resources=false",
        "app.platform.provision-resources=true",
        "app.platform.load-secrets-on-startup=true",
        "app.platform.rds.managed=false",
        "app.platform.rds.instance-identifier=phase5-rds",
        "app.platform.rds.master-username=root",
        "app.platform.rds.master-user-password=local-only-password",
        "app.platform.rds.startup-timeout-seconds=150",
        "app.platform.secrets.db-secret-id=phase5/db",
        "app.platform.secrets.signing-secret-id=phase5/signing",
        "app.platform.ssm.max-order-quantity-parameter=/phase5/max-order-quantity",
        "app.platform.ssm.notification-subject-template-parameter=/phase5/notification-subject-template",
        "app.platform.kms.key-alias=alias/phase5",
        "app.platform.iam.api-role-name=phase5-api",
        "app.platform.iam.order-worker-role-name=phase5-order-worker",
        "app.platform.iam.notification-role-name=phase5-notification",
        "app.redis.enabled=false"
})
@ActiveProfiles({"local", "test"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class Phase5PlatformIntegrationTest {
    @Container
    static final GenericContainer<?> floci = new GenericContainer<>(DockerImageName.parse("floci/floci:latest"))
            .withExposedPorts(4566)
            .withFileSystemBind("/var/run/docker.sock", "/var/run/docker.sock")
            .withEnv("FLOCI_HOSTNAME", "floci")
            .withEnv("FLOCI_SERVICES_DOCKER_NETWORK", "bridge")
            .waitingFor(Wait.forHttp("/_floci/health").forPort(4566).forStatusCode(200));

    @DynamicPropertySource
    static void aws(DynamicPropertyRegistry registry) {
        String endpoint = "http://" + floci.getHost() + ":" + floci.getMappedPort(4566);
        registry.add("app.aws.endpoint", () -> endpoint);
        registry.add("app.aws.public-endpoint", () -> endpoint);
        registry.add("app.aws.access-key", () -> "test");
        registry.add("app.aws.secret-key", () -> "test");
    }

    @Autowired RdsProvisioningService rds;
    @Autowired PlatformProperties platform;
    @Autowired MessagingProperties messaging;
    @Autowired S3Client s3;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void rdsInstanceEndpointDrivesFlywayMigrationsAndProbe() throws Exception {
        RdsProvisioningService.RdsInfo info = rds.ensureInstance(
                platform.rds().masterUsername(), platform.rds().masterUserPassword());
        assertTrue(info.available(), info.toString());
        assertEquals("mysql", info.engine());
        assertEquals("phase5-rds", info.instanceIdentifier());
        assertNotNull(info.endpointAddress());
        assertNotNull(info.endpointPort());
        assertTrue(info.endpointPort() > 0);

        String jdbcUrl = "jdbc:mysql://" + info.endpointAddress() + ":" + info.endpointPort()
                + "/" + platform.rds().databaseName()
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=UTC&characterEncoding=utf8";
        Flyway flyway = Flyway.configure()
                .dataSource(jdbcUrl, platform.rds().masterUsername(), platform.rds().masterUserPassword())
                .locations("classpath:db/migration")
                .connectRetries(30)
                .connectRetriesInterval(2)
                .load();
        MigrateResult migrated = flyway.migrate();
        assertEquals(4, migrated.migrationsExecuted);
        assertTrue(flyway.info().current().getVersion().getVersion().startsWith("4"));

        String probeBody = mvc.perform(get("/dev/probes/rds"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode probe = json.readTree(probeBody);
        assertTrue(probe.get("available").asBoolean(), probeBody);
        assertEquals(info.endpointAddress(), probe.get("endpointAddress").asString());
        assertEquals(info.endpointPort().intValue(), probe.get("endpointPort").asInt());

        String platformBody = mvc.perform(get("/dev/dashboard/platform"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode dashboard = json.readTree(platformBody);
        assertTrue(dashboard.get("rds").get("available").asBoolean(), platformBody);
        assertTrue(dashboard.get("secrets").get("ok").asBoolean(), platformBody);
        assertTrue(dashboard.get("parameters").get("ok").asBoolean(), platformBody);
        assertTrue(dashboard.get("kms").get("available").asBoolean(), platformBody);
        assertTrue(dashboard.get("identity").get("available").asBoolean(), platformBody);
        assertEquals(3, dashboard.get("roles").size());

        s3.createBucket(CreateBucketRequest.builder()
                .bucket(messaging.s3().invoicesBucket())
                .build());
        String kmsBody = mvc.perform(post("/dev/probes/kms"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode kmsProbe = json.readTree(kmsBody);
        assertTrue(kmsProbe.get("ok").asBoolean(), kmsBody);
        String objectKey = kmsProbe.get("objectKey").asString();
        assertTrue(s3.listObjectsV2(request -> request
                        .bucket(messaging.s3().invoicesBucket())
                        .prefix(objectKey))
                .contents().isEmpty(), "KMS probe object should be removed after verification");
    }
}
