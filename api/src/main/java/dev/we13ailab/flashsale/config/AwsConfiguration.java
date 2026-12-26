package dev.we13ailab.flashsale.config;

import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

@Configuration
@EnableConfigurationProperties({AwsProperties.class, MessagingProperties.class})
public class AwsConfiguration {

    @Bean
    public SqsClient sqsClient(AwsProperties properties) {
        return configure(SqsClient.builder(), properties).build();
    }

    @Bean
    public SnsClient snsClient(AwsProperties properties) {
        return configure(SnsClient.builder(), properties).build();
    }

    @Bean
    public DynamoDbClient dynamoDbClient(AwsProperties properties) {
        return configure(DynamoDbClient.builder(), properties).build();
    }

    @Bean
    public S3Client s3Client(AwsProperties properties) {
        return configure(S3Client.builder(), properties)
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(properties.hasEndpointOverride())
                        .build())
                .build();
    }

    @Bean
    public S3Presigner s3Presigner(AwsProperties properties) {
        S3Presigner.Builder builder = S3Presigner.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(properties.hasEndpointOverride())
                        .build());
        String endpoint = publicEndpoint(properties);
        if (endpoint != null) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }

    @Bean
    public SesClient sesClient(AwsProperties properties) {
        return configure(SesClient.builder(), properties).build();
    }

    private static String publicEndpoint(AwsProperties properties) {
        if (properties.publicEndpoint() != null && !properties.publicEndpoint().isBlank()) {
            return properties.publicEndpoint();
        }
        return properties.hasEndpointOverride() ? properties.endpoint() : null;
    }

    private static <B extends AwsClientBuilder<B, ?>> B configure(B builder, AwsProperties properties) {
        builder.region(Region.of(properties.region()));
        if (properties.hasEndpointOverride()) {
            builder.endpointOverride(URI.create(properties.endpoint()));
        }
        builder.credentialsProvider(credentials(properties));
        return builder;
    }

    private static AwsCredentialsProvider credentials(AwsProperties properties) {
        if (properties.accessKey() != null && !properties.accessKey().isBlank()
                && properties.secretKey() != null && !properties.secretKey().isBlank()) {
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        }
        return DefaultCredentialsProvider.create();
    }
}
