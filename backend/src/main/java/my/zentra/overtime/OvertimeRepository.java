package my.zentra.overtime;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OvertimeRepository extends JpaRepository<OvertimeRequest, Long> {
    List<OvertimeRequest> findByCompanyIdOrderByWorkDateDescIdDesc(Long companyId);
    List<OvertimeRequest> findByEmployeeIdOrderByWorkDateDescIdDesc(Long employeeId);
    List<OvertimeRequest> findByCompanyIdAndStatus(Long companyId, String status);
}
