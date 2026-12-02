package my.zentra.employee;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "employees")
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long departmentId;
    public Long managerId;
    public String employeeNo;
    public String fullName;
    public String email;
    public String icNo;
    public LocalDate birthDate;
    public boolean citizen;
    public String position;
    public LocalDate joinDate;
    public String status;
    public BigDecimal basicSalary;
    public String marital;
    public int children;
    public String bankName;
    public String bankAccount;
    public boolean skbbkOptOut;
    public Instant createdAt = Instant.now();
}
