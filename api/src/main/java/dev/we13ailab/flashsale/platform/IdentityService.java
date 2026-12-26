package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.iam.IamClient;
import software.amazon.awssdk.services.iam.model.IamException;
import software.amazon.awssdk.services.iam.model.ListRolePoliciesRequest;
import software.amazon.awssdk.services.sts.StsClient;
import software.amazon.awssdk.services.sts.model.GetCallerIdentityRequest;

@Service
public class IdentityService {
    private final StsClient sts;
    private final IamClient iam;
    private final PlatformProperties props;
    private final AwsResilience resilience;

    public IdentityService(StsClient sts, IamClient iam, PlatformProperties props,
                           AwsResilience resilience) {
        this.sts = sts;
        this.iam = iam;
        this.props = props;
        this.resilience = resilience;
    }

    public IdentityInfo callerIdentity() {
        IdentityInfo identity = resilience.execute("sts", "get caller identity", () -> {
            var response = sts.getCallerIdentity(GetCallerIdentityRequest.builder().build());
            return new IdentityInfo(true, response.account(), response.arn(), response.userId());
        }, () -> new IdentityInfo(false, null, null, null));
        return identity == null ? new IdentityInfo(false, null, null, null) : identity;
    }

    public List<RoleInfo> inspectRoles() {
        List<RoleInfo> roles = resilience.execute("iam", "inspect workload roles", () -> {
            List<RoleInfo> found = new ArrayList<>();
            for (String roleName : List.of(props.iam().apiRoleName(),
                    props.iam().orderWorkerRoleName(), props.iam().notificationRoleName())) {
                found.add(roleInfo(roleName));
            }
            return found;
        }, () -> List.of());
        return roles == null ? List.of() : roles;
    }

    private RoleInfo roleInfo(String roleName) {
        try {
            var role = iam.getRole(builder -> builder.roleName(roleName)).role();
            List<String> policies = iam.listRolePolicies(ListRolePoliciesRequest.builder()
                    .roleName(roleName)
                    .build()).policyNames();
            return new RoleInfo(roleName, true, role.arn(), List.copyOf(policies));
        } catch (IamException missing) {
            String code = missing.awsErrorDetails() == null ? null : missing.awsErrorDetails().errorCode();
            if ("NoSuchEntity".equalsIgnoreCase(code)) {
                return new RoleInfo(roleName, false, null, List.of());
            }
            throw missing;
        }
    }

    public record IdentityInfo(boolean available, String account, String arn, String userId) {
    }

    public record RoleInfo(String roleName, boolean available, String arn, List<String> inlinePolicies) {
    }
}
