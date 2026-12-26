package dev.we13ailab.flashsale.config;

import com.zaxxer.hikari.HikariDataSource;
import dev.we13ailab.flashsale.platform.RdsProvisioningService;
import dev.we13ailab.flashsale.platform.SecretsService;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
@Profile("local")
public class LocalRdsDataSourceConfiguration {
    private static final Logger log = LoggerFactory.getLogger(LocalRdsDataSourceConfiguration.class);

    @Bean
    @ConditionalOnProperty(prefix = "app.platform.rds", name = "managed", havingValue = "true")
    public DataSource dataSource(PlatformProperties platform, SecretsService secrets,
                                 RdsProvisioningService rds) {
        PlatformProperties.Rds config = platform.rds();
        String secretId = platform.secrets().dbSecretId();
        secrets.ensureSecret(secretId, Map.of(
                "username", requireText(config.masterUsername(), "RDS master username"),
                "password", requireText(config.masterUserPassword(), "RDS master password")));
        Map<String, String> credentials = secrets.readJsonFields(secretId);
        String username = requireText(credentials.get("username"), "secret username");
        String password = requireText(credentials.get("password"), "secret password");

        RdsProvisioningService.RdsInfo instance = rds.ensureInstance(username, password);
        String database = config.databaseName() == null || config.databaseName().isBlank()
                ? "flashsale" : config.databaseName().trim();
        String jdbcUrl = "jdbc:mysql://" + instance.endpointAddress() + ":" + instance.endpointPort()
                + "/" + database
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=UTC&characterEncoding=utf8";
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("flashsale-rds");
        dataSource.setJdbcUrl(jdbcUrl);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        dataSource.setConnectionTimeout(5000);
        dataSource.setMaximumPoolSize(10);
        dataSource.setInitializationFailTimeout(-1);
        log.atInfo().addKeyValue("instanceIdentifier", config.instanceIdentifier())
                .addKeyValue("endpoint", instance.endpointAddress() + ":" + instance.endpointPort())
                .addKeyValue("database", database)
                .log("Configured Spring Data JPA datasource from Floci RDS endpoint");
        return dataSource;
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(label + " is not configured");
        }
        return value;
    }
}
