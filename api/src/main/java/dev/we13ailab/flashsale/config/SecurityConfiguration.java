package dev.we13ailab.flashsale.config;

import dev.we13ailab.flashsale.platform.CognitoService;
import java.util.List;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {
    @Bean
    public SecurityFilterChain applicationSecurity(HttpSecurity http, Phase6Properties properties,
                                                   ObjectMapper json)
            throws Exception {
        if (!properties.cognito().enabled()) {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                    .build();
        }
        return http.csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/api/orders/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> writeProblem(
                                json, response, HttpStatus.UNAUTHORIZED, "Authentication is required"))
                        .accessDeniedHandler((request, response, error) -> writeProblem(
                                json, response, HttpStatus.FORBIDDEN, "Access is denied")))
                .oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()))
                .build();
    }

    private static void writeProblem(ObjectMapper json, HttpServletResponse response,
                                     HttpStatus status, String detail) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), ProblemDetail.forStatusAndDetail(status, detail));
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.phase6.cognito", name = "enabled", havingValue = "true")
    public JwtDecoder cognitoJwtDecoder(CognitoService cognito) {
        CognitoService.IdentitySettings identity = cognito.identitySettings();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(identity.jwksUri())
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        OAuth2TokenValidator<Jwt> issuerValidator = JwtValidators.createDefaultWithIssuer(identity.issuer());
        String expectedClientId = identity.appClientId();
        OAuth2TokenValidator<Jwt> cognitoAccessTokenValidator = token -> {
            boolean accessToken = "access".equals(token.getClaimAsString("token_use"));
            String clientId = token.getClaimAsString("client_id");
            boolean clientMatches = expectedClientId == null || expectedClientId.equals(clientId);
            if (accessToken && clientMatches) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                    "Token must be a Cognito access token issued to the configured app client", null));
        };
        decoder.setJwtValidator(token -> {
            OAuth2TokenValidatorResult issuerResult = issuerValidator.validate(token);
            OAuth2TokenValidatorResult accessResult = cognitoAccessTokenValidator.validate(token);
            if (issuerResult.hasErrors() || accessResult.hasErrors()) {
                List<OAuth2Error> errors = new java.util.ArrayList<>();
                errors.addAll(issuerResult.getErrors());
                errors.addAll(accessResult.getErrors());
                return OAuth2TokenValidatorResult.failure(errors);
            }
            return OAuth2TokenValidatorResult.success();
        });
        return decoder;
    }
}
