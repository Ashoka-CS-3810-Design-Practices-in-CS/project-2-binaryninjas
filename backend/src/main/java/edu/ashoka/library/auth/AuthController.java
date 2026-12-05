package edu.ashoka.library.auth;

import edu.ashoka.library.security.Auth;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final AuthService auth;
    public AuthController(AuthService auth) { this.auth = auth; }

    public record LoginReq(@NotBlank @Email String email, @NotBlank String password) {}
    public record RefreshReq(String refreshToken) {}

    @PostMapping("/auth/login")
    public Map<String, Object> login(@Valid @RequestBody LoginReq r) { return auth.login(r.email(), r.password()); }

    @PostMapping("/auth/refresh")
    public Map<String, Object> refresh(@RequestBody RefreshReq r) { return auth.refresh(r.refreshToken()); }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@RequestBody(required = false) RefreshReq r) {
        auth.logout(r == null ? null : r.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/auth/me")
    public AuthService.UserView me() { return auth.loadUser(Auth.id()); }

    @GetMapping("/health")
    public Map<String, String> health() { return Map.of("status", "UP"); }
}
