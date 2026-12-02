package my.zentra.company;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DepartmentRepository extends JpaRepository<Department, Long> {
    List<Department> findByCompanyIdOrderByNameAsc(Long companyId);
}
