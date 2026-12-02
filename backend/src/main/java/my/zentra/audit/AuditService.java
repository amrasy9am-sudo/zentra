package my.zentra.audit;

import my.zentra.common.AuthUser;
import my.zentra.common.Current;
import org.springframework.stereotype.Service;

/** Append-only audit trail. There is no update or delete path for audit rows. */
@Service
public class AuditService {
    private final AuditLogRepository repo;

    public AuditService(AuditLogRepository repo) {
        this.repo = repo;
    }

    public void log(Long companyId, String action, String entity, String detail) {
        AuthUser u = Current.userOrNull();
        AuditLog a = new AuditLog();
        a.companyId = companyId;
        a.actor = u == null ? "System" : u.name();
        a.action = action;
        a.entity = entity;
        a.detail = detail == null ? null : (detail.length() > 590 ? detail.substring(0, 590) : detail);
        repo.save(a);
    }
}
