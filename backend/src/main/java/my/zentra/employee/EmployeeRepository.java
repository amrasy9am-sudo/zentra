package my.zentra.employee;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {
    List<Employee> findByCompanyIdOrderByFullNameAsc(Long companyId);
    List<Employee> findByCompanyIdAndStatusNot(Long companyId, String status);
    Optional<Employee> findByIdAndCompanyId(Long id, Long companyId);
    long countByCompanyIdAndStatusNot(Long companyId, String status);
}
