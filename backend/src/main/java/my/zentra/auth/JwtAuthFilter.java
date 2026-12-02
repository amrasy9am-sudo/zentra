package my.zentra.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import my.zentra.common.AuthUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final AppUserRepository users;

    public JwtAuthFilter(JwtService jwt, AppUserRepository users) {
        this.jwt = jwt;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String h = req.getHeader("Authorization");
        if (h != null && h.startsWith("Bearer ")) {
            final AuthUser u = parseOrNull(h.substring(7));
            // a valid token for an account that no longer exists (the demo tenant is rebuilt daily) ends the session
            if (u == null || users.findById(u.userId()).filter(a -> a.companyId.equals(u.companyId())).isEmpty()) {
                SecurityContextHolder.clearContext();
                if (isPublic(req.getRequestURI())) {
                    // a stale token never blocks public pages such as the calculator or sign-in
                    chain.doFilter(req, res);
                    return;
                }
                res.setStatus(401);
                res.setContentType("application/problem+json");
                res.getWriter().write("{\"status\":401,\"detail\":\"Your session has ended. Sign in again.\"}");
                return;
            }
            try {
                var auth = new UsernamePasswordAuthenticationToken(u, null, List.of(new SimpleGrantedAuthority("ROLE_" + u.role())));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(req, res);
    }

    static boolean isPublic(String path) {
        return path.startsWith("/api/v1/public/") || path.startsWith("/api/v1/auth/") || path.startsWith("/actuator/")
                || path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui") || path.equals("/error");
    }

    private AuthUser parseOrNull(String token) {
        try {
            return jwt.parse(token);
        } catch (Exception ex) {
            return null;
        }
    }
}
