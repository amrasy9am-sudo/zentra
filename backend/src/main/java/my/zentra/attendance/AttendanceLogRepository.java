package my.zentra.attendance;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceLogRepository extends JpaRepository<AttendanceLog, Long> {
    List<AttendanceLog> findByCompanyIdAndWorkDate(Long companyId, LocalDate workDate);
    Optional<AttendanceLog> findFirstByEmployeeIdAndWorkDate(Long employeeId, LocalDate workDate);
    List<AttendanceLog> findByCompanyIdAndWorkDateBetween(Long companyId, LocalDate from, LocalDate to);
    List<AttendanceLog> findByEmployeeIdAndWorkDateBetweenOrderByWorkDateDesc(Long employeeId, LocalDate from, LocalDate to);
}
