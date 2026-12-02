package my.zentra.helpdesk;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketRepository extends JpaRepository<Ticket, Long> {
    List<Ticket> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<Ticket> findByRequesterEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    Optional<Ticket> findByIdAndCompanyId(Long id, Long companyId);
    long countByCompanyId(Long companyId);
}
