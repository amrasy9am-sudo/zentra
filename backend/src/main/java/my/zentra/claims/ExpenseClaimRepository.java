package my.zentra.claims;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseClaimRepository extends JpaRepository<ExpenseClaim, Long> {
    List<ExpenseClaim> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<ExpenseClaim> findByEmployeeIdOrderByExpenseDateDescIdDesc(Long employeeId);
    List<ExpenseClaim> findByCompanyIdAndStatus(Long companyId, String status);
}
