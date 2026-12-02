package my.zentra.helpdesk;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketCategoryRepository extends JpaRepository<TicketCategory, Long> {
    List<TicketCategory> findByCompanyIdOrderByIdAsc(Long companyId);
}
