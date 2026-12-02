package my.zentra.payroll;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayrollRunRepository extends JpaRepository<PayrollRun, Long> {
    List<PayrollRun> findByCompanyIdOrderByPeriodDesc(Long companyId);
    Optional<PayrollRun> findByCompanyIdAndPeriod(Long companyId, String period);
    Optional<PayrollRun> findByIdAndCompanyId(Long id, Long companyId);
}
