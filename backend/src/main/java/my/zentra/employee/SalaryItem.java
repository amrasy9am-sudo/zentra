package my.zentra.employee;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "salary_items")
public class SalaryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public String code;
    public String label;
    public BigDecimal amount;
    public boolean recurring;
    public String period;
    public boolean epf;
    public boolean socso;
    public boolean pcb;
    public boolean additional;
}
