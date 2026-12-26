package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.platform.CognitoService;
import dev.we13ailab.flashsale.platform.Phase6DashboardService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
@RequestMapping("/dev/dashboard")
public class Phase6DashboardController {
    private final Phase6DashboardService phase6;
    private final CognitoService cognito;

    public Phase6DashboardController(Phase6DashboardService phase6, CognitoService cognito) {
        this.phase6 = phase6;
        this.cognito = cognito;
    }

    @GetMapping("/phase6")
    public Phase6DashboardService.Phase6Overview phase6() {
        return phase6.overview();
    }

    @PostMapping("/phase6/expiry/trigger")
    public Phase6DashboardService.ExpiryTrigger triggerExpiry() {
        return phase6.triggerExpiryScan();
    }

    @PostMapping("/cognito/users")
    @ResponseStatus(HttpStatus.CREATED)
    public CognitoService.SignUpResult createUser(@Valid @RequestBody SignUpRequest request) {
        return cognito.signUp(request.username(), request.email(), request.password());
    }

    @PostMapping("/cognito/users/confirm")
    public UserConfirmation confirmUser(@Valid @RequestBody UsernameRequest request) {
        cognito.confirmUser(request.username());
        return new UserConfirmation(true, request.username());
    }

    @PostMapping("/cognito/token")
    public CognitoService.AccessToken authenticate(@Valid @RequestBody AuthenticateRequest request) {
        return cognito.authenticate(request.username(), request.password());
    }

    public record SignUpRequest(@NotBlank @Size(max = 128) String username,
                                @NotBlank @Email @Size(max = 254) String email,
                                @NotBlank @Size(min = 8, max = 256) String password) {
    }

    public record UsernameRequest(@NotBlank @Size(max = 128) String username) {
    }

    public record AuthenticateRequest(@NotBlank @Size(max = 128) String username,
                                      @NotBlank @Size(max = 256) String password) {
    }

    public record UserConfirmation(boolean confirmed, String username) {
    }
}
