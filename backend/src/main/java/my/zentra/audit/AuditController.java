package my.zentra.audit;

import my.zentra.common.Current;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {
    private final AuditLogRepository repo;

    public AuditController(AuditLogRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    @PreAuthorize("hasRole('HR_ADMIN')")
    public List<AuditLog> list() {
        return repo.findTop200ByCompanyIdOrderByCreatedAtDesc(Current.user().companyId());
    }
}
