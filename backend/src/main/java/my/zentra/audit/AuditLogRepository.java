package my.zentra.audit;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findTop200ByCompanyIdOrderByCreatedAtDesc(Long companyId);
}
