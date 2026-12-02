package my.zentra.employee;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalaryItemRepository extends JpaRepository<SalaryItem, Long> {
    List<SalaryItem> findByEmployeeId(Long employeeId);
    List<SalaryItem> findByCompanyId(Long companyId);
}
