package my.zentra.documents;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LetterRepository extends JpaRepository<Letter, Long> {
    List<Letter> findByEmployeeIdOrderByCreatedAtDesc(Long employeeId);
    List<Letter> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    Optional<Letter> findFirstByCode(String code);
}
