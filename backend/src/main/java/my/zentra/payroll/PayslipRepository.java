package my.zentra.payroll;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PayslipRepository extends JpaRepository<Payslip, Long> {
    List<Payslip> findByRunIdOrderByIdAsc(Long runId);
    List<Payslip> findByEmployeeIdOrderByPeriodDesc(Long employeeId);
    Optional<Payslip> findByIdAndCompanyId(Long id, Long companyId);
    Optional<Payslip> findFirstByVerificationCode(String code);
    void deleteByRunId(Long runId);
    List<Payslip> findByEmployeeIdAndPeriodStartingWith(Long employeeId, String yearPrefix);
}
