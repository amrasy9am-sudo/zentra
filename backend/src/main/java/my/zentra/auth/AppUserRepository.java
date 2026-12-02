package my.zentra.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByEmailIgnoreCase(String email);
    Optional<AppUser> findFirstByCompanyIdAndRoleAndDemoTrue(Long companyId, String role);
    List<AppUser> findByCompanyIdAndRole(Long companyId, String role);
}
