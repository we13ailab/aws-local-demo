package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PlatformOverviewService {
    private final PlatformProperties props;
    private final RdsProvisioningService rds;
    private final SecretsProbeService secrets;
    private final PlatformSettingsService parameters;
    private final KmsService kms;
    private final IdentityService identity;

    public PlatformOverviewService(PlatformProperties props, RdsProvisioningService rds,
                                   SecretsProbeService secrets, PlatformSettingsService parameters,
                                   KmsService kms, IdentityService identity) {
        this.props = props;
        this.rds = rds;
        this.secrets = secrets;
        this.parameters = parameters;
        this.kms = kms;
        this.identity = identity;
    }

    public PlatformOverview overview() {
        return new PlatformOverview(
                props.provisionResources(),
                rds.describe(),
                secrets.probe(),
                parameters.snapshot(),
                kms.describe(),
                identity.callerIdentity(),
                identity.inspectRoles());
    }

    public record PlatformOverview(boolean provisionResources, RdsProvisioningService.RdsInfo rds,
                                   SecretsProbeService.SecretsProbeResponse secrets,
                                   PlatformSettingsService.ParametersResponse parameters,
                                   KmsService.KeyInfo kms, IdentityService.IdentityInfo identity,
                                   List<IdentityService.RoleInfo> roles) {
    }
}
