package my.zentra.leave;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {
    List<LeaveRequest> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<LeaveRequest> findByEmployeeIdOrderByStartDateDesc(Long employeeId);
    List<LeaveRequest> findByCompanyIdAndStartDateLessThanEqualAndEndDateGreaterThanEqual(Long companyId, LocalDate end, LocalDate start);
}
