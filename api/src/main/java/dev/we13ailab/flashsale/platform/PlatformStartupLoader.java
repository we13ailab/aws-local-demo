package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class PlatformStartupLoader implements ApplicationRunner {
    private final PlatformProperties props;
    private final SecretsService secrets;

    public PlatformStartupLoader(PlatformProperties props, SecretsService secrets) {
        this.props = props;
        this.secrets = secrets;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.loadSecretsOnStartup() && !props.provisionResources()) {
            return;
        }
        secrets.loadAtStartup(props.secrets().dbSecretId());
        secrets.loadAtStartup(props.secrets().signingSecretId());
    }
}
