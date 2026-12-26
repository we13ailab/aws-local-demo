package dev.we13ailab.flashsale.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {
    @Bean
    public OpenAPI flashSaleOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FlashSale Cloud Lab API")
                        .version("v1")
                        .description("""
                                Flash-sale orders, inventory, and AWS integration lab.

                                MySQL is the source of truth for products, inventory, orders, and the transactional
                                outbox. Phase 3 adds SQS-backed order work processing with idempotent worker receipts
                                and a dead-letter queue. Phase 4 adds SNS status fanout to a DynamoDB timeline
                                projection, SES order notifications, and S3 invoice documents with presigned URLs.
                                Phase 5 adds Floci RDS, Secrets Manager, SSM, KMS, and IAM/STS. Phase 6 adds
                                reservation expiry through EventBridge and Cognito JWT authentication for order APIs.

                                Local diagnostic endpoints under `/dev/**` are only mapped in the `local` profile.
                                `POST /api/orders` requires an `Idempotency-Key` header and returns `201 Created` on the
                                first request or `200 OK` when replaying the same key.
                                """)
                        .contact(new Contact().name("FlashSale Cloud Lab"))
                        .license(new License().name("Internal demo")))
                .components(new Components().addSecuritySchemes("CognitoBearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP)
                                .scheme("bearer").bearerFormat("JWT")))
                .servers(List.of(new Server().url("/").description("Same-origin API server")));
    }
}
