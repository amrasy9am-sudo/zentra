package my.zentra.claims;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "expense_claims")
public class ExpenseClaim {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public String category;
    public LocalDate expenseDate;
    public String description;
    public BigDecimal km;
    public BigDecimal amount;
    public String receiptName;
    public String receiptType;
    public String status;
    public String managerName;
    public Instant managerAt;
    public String hrName;
    public Instant hrAt;
    public String comment;
    public String paidPeriod;
    public Instant createdAt = Instant.now();
}
