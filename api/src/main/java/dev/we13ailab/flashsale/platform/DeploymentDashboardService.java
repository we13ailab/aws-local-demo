package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.Phase7Properties;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.ecr.EcrClient;
import software.amazon.awssdk.services.ecr.model.DescribeImagesRequest;
import software.amazon.awssdk.services.ecr.model.DescribeRepositoriesRequest;
import software.amazon.awssdk.services.eks.EksClient;
import software.amazon.awssdk.services.eks.model.DescribeClusterRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("local")
public class DeploymentDashboardService {
    private static final Path SERVICE_ACCOUNT = Path.of("/var/run/secrets/kubernetes.io/serviceaccount");
    private final Phase7Properties properties;
    private final EksClient eks;
    private final EcrClient ecr;
    private final AwsResilience resilience;
    private final ObjectMapper json;

    public DeploymentDashboardService(Phase7Properties properties, EksClient eks, EcrClient ecr,
                                      AwsResilience resilience, ObjectMapper json) {
        this.properties = properties;
        this.eks = eks;
        this.ecr = ecr;
        this.resilience = resilience;
        this.json = json;
    }

    public DeploymentOverview overview() {
        if (!properties.dashboardEnabled()) {
            return new DeploymentOverview(false, properties.clusterName(), properties.namespace(),
                    properties.releaseName(), ClusterStatus.notConfigured(),
                    RepositoryStatus.notConfigured(properties.ecrRepository()),
                    new KubernetesStatus(false, "Phase 7 deployment dashboard is disabled", List.of(), List.of()));
        }
        ClusterStatus cluster = resilience.execute("eks", "describe deployment cluster", () -> {
            var response = eks.describeCluster(DescribeClusterRequest.builder()
                    .name(properties.clusterName()).build());
            var value = response.cluster();
            return new ClusterStatus(true, value.statusAsString(), value.endpoint(), value.version());
        }, () -> new ClusterStatus(false, "unavailable", null, null));
        RepositoryStatus repository = resilience.execute("ecr", "describe deployment image", () -> {
            var details = ecr.describeRepositories(DescribeRepositoriesRequest.builder()
                            .repositoryNames(properties.ecrRepository()).build()).repositories();
            if (details.isEmpty()) {
                return RepositoryStatus.notConfigured(properties.ecrRepository());
            }
            var value = details.get(0);
            var images = ecr.describeImages(DescribeImagesRequest.builder()
                            .repositoryName(properties.ecrRepository()).build()).imageDetails();
            var latest = images.stream().filter(image -> image.imageTags() != null)
                    .flatMap(image -> image.imageTags().stream()
                            .map(tag -> new TaggedImage(tag, image.imageDigest(), image.imagePushedAt())))
                    .max(java.util.Comparator.comparing(TaggedImage::pushedAt,
                            java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())))
                    .orElse(null);
            return new RepositoryStatus(true, value.repositoryUri(), latest == null ? null : latest.tag(),
                    latest == null ? null : latest.digest(),
                    latest == null || latest.pushedAt() == null ? null : latest.pushedAt().toString());
        }, () -> new RepositoryStatus(false, properties.ecrRepository(), null, null, null));
        return new DeploymentOverview(true, properties.clusterName(), properties.namespace(),
                properties.releaseName(), cluster, repository, kubernetesStatus());
    }

    private KubernetesStatus kubernetesStatus() {
        Path tokenPath = SERVICE_ACCOUNT.resolve("token");
        Path caPath = SERVICE_ACCOUNT.resolve("ca.crt");
        if (!Files.isReadable(tokenPath) || !Files.isReadable(caPath)) {
            return new KubernetesStatus(false, "Dashboard is not running in a Kubernetes pod", List.of(), List.of());
        }
        try {
            String token = Files.readString(tokenPath, StandardCharsets.UTF_8).trim();
            String host = System.getenv().getOrDefault("KUBERNETES_SERVICE_HOST", "kubernetes.default.svc");
            String port = System.getenv().getOrDefault("KUBERNETES_SERVICE_PORT_HTTPS", "443");
            URI uri = URI.create("https://" + host + ":" + port + "/apis/apps/v1/namespaces/"
                    + encode(properties.namespace()) + "/deployments");
            HttpResponse<String> response = HttpClient.newBuilder()
                    .sslContext(serviceAccountSslContext(caPath))
                    .connectTimeout(Duration.ofSeconds(3))
                    .build()
                    .send(HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofSeconds(5))
                            .header("Authorization", "Bearer " + token)
                            .header("Accept", "application/json")
                            .GET().build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new KubernetesStatus(false, "Kubernetes API returned HTTP " + response.statusCode(),
                        List.of(), List.of());
            }
            JsonNode root = json.readTree(response.body());
            List<DeploymentStatus> deployments = new ArrayList<>();
            for (JsonNode deployment : root.path("items")) {
                JsonNode metadata = deployment.path("metadata");
                JsonNode spec = deployment.path("spec");
                JsonNode status = deployment.path("status");
                List<String> images = new ArrayList<>();
                for (JsonNode container : spec.path("template").path("spec").path("containers")) {
                    images.add(container.path("image").asString());
                }
                deployments.add(new DeploymentStatus(metadata.path("name").asString(),
                        spec.path("replicas").asInt(0), status.path("readyReplicas").asInt(0),
                        status.path("availableReplicas").asInt(0), images,
                        metadata.path("creationTimestamp").asString(null)));
            }
            return new KubernetesStatus(true, "connected", deployments, List.of());
        } catch (IOException | InterruptedException | java.security.GeneralSecurityException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return new KubernetesStatus(false, "Unable to read deployment status: "
                    + error.getClass().getSimpleName(), List.of(), List.of());
        }
    }

    private static SSLContext serviceAccountSslContext(Path caPath)
            throws IOException, java.security.GeneralSecurityException {
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        Collection<? extends Certificate> certificates;
        try (InputStream input = Files.newInputStream(caPath)) {
            certificates = factory.generateCertificates(input);
        }
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        int index = 0;
        for (Certificate certificate : certificates) {
            trustStore.setCertificateEntry("kubernetes-ca-" + index++, certificate);
        }
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustManagers.getTrustManagers(), null);
        return context;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private record TaggedImage(String tag, String digest, java.time.Instant pushedAt) {
    }

    public record DeploymentOverview(boolean enabled, String clusterName, String namespace,
                                     String releaseName, ClusterStatus cluster, RepositoryStatus repository,
                                     KubernetesStatus kubernetes) {
    }

    public record ClusterStatus(boolean available, String status, String endpoint, String version) {
        static ClusterStatus notConfigured() {
            return new ClusterStatus(false, "not configured", null, null);
        }
    }

    public record RepositoryStatus(boolean available, String repositoryUri,
                                   String latestTag, String imageDigest, String pushedAt) {
        static RepositoryStatus notConfigured(String name) {
            return new RepositoryStatus(false, name, null, null, null);
        }
    }

    public record KubernetesStatus(boolean available, String message,
                                   List<DeploymentStatus> deployments, List<String> pods) {
    }

    public record DeploymentStatus(String name, int desiredReplicas, int readyReplicas,
                                   int availableReplicas, List<String> images, String createdAt) {
    }
}
