package my.zentra.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public String email;
    public String passwordHash;
    public String role;
    public String displayName;
    public boolean demo;
    public Instant createdAt = Instant.now();
}
