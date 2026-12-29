package dev.orbnoc.web.api;

import dev.orbnoc.domain.User;
import dev.orbnoc.service.AccountSecurityService;
import dev.orbnoc.service.AuthService;
import dev.orbnoc.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AccountSecurityController {

    private final AuthService auth;
    private final AccountSecurityService security;
    private final UserService users;

    public AccountSecurityController(AuthService auth, AccountSecurityService security, UserService users) {
        this.auth = auth;
        this.security = security;
        this.users = users;
    }

    @GetMapping("/api/auth/2fa")
    Dto.TwoFactorStatus status(HttpServletRequest request) {
        return security.status(auth.requireUser(request).getId());
    }

    @PostMapping("/api/auth/2fa/setup")
    Dto.TwoFactorSetup setup(@RequestBody Dto.TwoFactorIn body, HttpServletRequest request) {
        return security.setup(auth.requireUser(request), body.password());
    }

    @PostMapping("/api/auth/2fa/enable")
    Map<String, Object> enable(
            @RequestBody Dto.TwoFactorIn body, HttpServletRequest request, HttpServletResponse response) {
        User user = auth.requireUser(request);
        String ip = AuthService.clientIp(request);
        var codes = security.enable(user, body.code(), ip);
        auth.setSessionCookie(response, users.reload(user.getId()), ip); // esta sessão continua
        return Map.of("recovery_codes", codes);
    }

    @PostMapping("/api/auth/2fa/disable")
    Map<String, Object> disable(
            @RequestBody Dto.TwoFactorIn body, HttpServletRequest request, HttpServletResponse response) {
        User user = auth.requireUser(request);
        String ip = AuthService.clientIp(request);
        security.disable(user, body.password(), body.code(), ip);
        auth.setSessionCookie(response, users.reload(user.getId()), ip);
        return Map.of("success", true);
    }

    @PostMapping("/api/users/{id}/2fa/reset")
    Map<String, Object> adminReset(@PathVariable Long id, HttpServletRequest request) {
        User admin = auth.requireAdmin(request);
        security.adminReset(admin, id, AuthService.clientIp(request));
        return Map.of("success", true);
    }
}
