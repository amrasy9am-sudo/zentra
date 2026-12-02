package my.zentra.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import my.zentra.audit.AuditService;
import my.zentra.common.ApiException;
import my.zentra.company.CompanyRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AppUserRepository users;
    private final CompanyRepository companies;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AuditService audit;
    /** email -> {failed attempts, epoch millis of the first failure in the current window} */
    private final Map<String, long[]> failures = new ConcurrentHashMap<>();
    private static final long LOCK_WINDOW_MS = 15 * 60 * 1000L;

    public AuthController(AppUserRepository users, CompanyRepository companies, PasswordEncoder encoder, JwtService jwt, AuditService audit) {
        this.users = users;
        this.companies = companies;
        this.encoder = encoder;
        this.jwt = jwt;
        this.audit = audit;
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
    }

    public record TokenResponse(String token, String role, String name, Long employeeId) {
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        String key = req.email().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        long[] f = failures.compute(key, (k, v) -> v == null || now - v[1] > LOCK_WINDOW_MS ? new long[]{0, now} : v);
        if (f[0] >= 5) {
            throw new ApiException(429, "Too many failed attempts. Wait 15 minutes, then try again.");
        }
        AppUser u = users.findByEmailIgnoreCase(req.email()).orElse(null);
        if (u == null || u.demo || !encoder.matches(req.password(), u.passwordHash)) {
            f[0]++;
            throw new ApiException(401, "The email or password is not correct.");
        }
        failures.remove(key);
        return new TokenResponse(jwt.issue(u), u.role, u.displayName, u.employeeId);
    }

    /** One-click demo sign-in for recruiters: HR_ADMIN, MANAGER or EMPLOYEE. */
    @PostMapping("/demo/{role}")
    public TokenResponse demo(@PathVariable String role) {
        String r = role.toUpperCase(Locale.ROOT).replace('-', '_');
        if (!r.equals("HR_ADMIN") && !r.equals("MANAGER") && !r.equals("EMPLOYEE")) {
            throw ApiException.bad("Choose HR_ADMIN, MANAGER or EMPLOYEE.");
        }
        Long companyId = companies.findAll().stream().findFirst().orElseThrow(() -> new ApiException(503, "The demo company is being prepared. Try again in a minute.")).id;
        AppUser u = users.findFirstByCompanyIdAndRoleAndDemoTrue(companyId, r)
                .orElseThrow(() -> new ApiException(503, "The demo company is being prepared. Try again in a minute."));
        return new TokenResponse(jwt.issue(u), u.role, u.displayName, u.employeeId);
    }
}
