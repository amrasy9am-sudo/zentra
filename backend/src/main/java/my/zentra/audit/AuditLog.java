package my.zentra.audit;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String actor;
    public String action;
    public String entity;
    public String detail;
    public Instant createdAt = Instant.now();
}
