package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.platform.IdentityService;
import dev.we13ailab.flashsale.platform.KmsService;
import dev.we13ailab.flashsale.platform.PlatformSettingsService;
import dev.we13ailab.flashsale.platform.RdsProvisioningService;
import dev.we13ailab.flashsale.platform.SecretsProbeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Local Platform Diagnostics",
        description = "Local-profile-only probes for RDS, Secrets Manager, SSM, KMS, IAM, and STS")
@Profile("local")
@RestController
@RequestMapping("/dev/probes")
public class PlatformProbeController {
    private final SecretsProbeService secrets;
    private final PlatformSettingsService parameters;
    private final KmsService kms;
    private final RdsProvisioningService rds;
    private final IdentityService identity;

    public PlatformProbeController(SecretsProbeService secrets, PlatformSettingsService parameters,
                                   KmsService kms, RdsProvisioningService rds,
                                   IdentityService identity) {
        this.secrets = secrets;
        this.parameters = parameters;
        this.kms = kms;
        this.rds = rds;
        this.identity = identity;
    }

    @Operation(summary = "Probe Secrets Manager",
            description = "Reports only whether configured database and signing secrets are readable. "
                    + "Secret values are never returned.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Read status for each configured secret")
    })
    @GetMapping("/secrets")
    public SecretsProbeService.SecretsProbeResponse secrets() {
        return secrets.probe();
    }

    @Operation(summary = "Read non-secret SSM parameters",
            description = "Returns parsed non-secret values loaded from Parameter Store with a TTL cache.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Parsed parameter values")
    })
    @GetMapping("/parameters")
    public PlatformSettingsService.ParametersResponse parameters() {
        return parameters.snapshot();
    }

    @Operation(summary = "Run a KMS and SSE-KMS S3 probe",
            description = "Encrypts and decrypts a random probe value with the configured KMS key, "
                    + "then stores and reads a small S3 object using SSE-KMS.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "KMS and encrypted S3 round trip succeeded"),
            @ApiResponse(responseCode = "503", description = "KMS or S3 unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostMapping("/kms")
    public KmsService.KmsProbeResponse kms() {
        KmsService.KmsProbeResponse response = kms.probeEncryptedObject();
        if (!response.ok()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KMS probe failed");
        }
        return response;
    }

    @Operation(summary = "Describe the Floci RDS instance",
            description = "Returns the live RDS MySQL instance status and the returned endpoint host and port.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "RDS instance metadata")
    })
    @GetMapping("/rds")
    public RdsProvisioningService.RdsInfo rds() {
        return rds.describe();
    }

    @Operation(summary = "Probe STS and IAM workload roles",
            description = "Returns the STS caller identity and inline policy names for the configured workload roles.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Caller identity and role summaries")
    })
    @GetMapping("/identity")
    public IdentityProbeResponse identity() {
        return new IdentityProbeResponse(identity.callerIdentity(), identity.inspectRoles());
    }

    public record IdentityProbeResponse(IdentityService.IdentityInfo caller, List<IdentityService.RoleInfo> roles) {
    }
}
