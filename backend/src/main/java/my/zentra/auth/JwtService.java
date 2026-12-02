package my.zentra.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import my.zentra.common.AuthUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Service
public class JwtService {
    private final SecretKey key;
    private final int hours;

    public JwtService(@Value("${zentra.jwt-secret}") String secret, @Value("${zentra.jwt-hours}") int hours) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.hours = hours;
    }

    public String issue(AppUser u) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(u.id))
                .claim("cid", u.companyId)
                .claim("eid", u.employeeId)
                .claim("role", u.role)
                .claim("name", u.displayName)
                .claim("demo", u.demo)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(hours, ChronoUnit.HOURS)))
                .signWith(key)
                .compact();
    }

    public AuthUser parse(String token) {
        Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        Number eid = c.get("eid", Number.class);
        Boolean demo = c.get("demo", Boolean.class);
        return new AuthUser(Long.valueOf(c.getSubject()), c.get("cid", Number.class).longValue(),
                eid == null ? null : eid.longValue(), c.get("role", String.class), c.get("name", String.class),
                demo != null && demo);
    }
}
