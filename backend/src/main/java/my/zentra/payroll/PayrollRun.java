package my.zentra.payroll;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "payroll_runs")
public class PayrollRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String period;
    public LocalDate payDate;
    public String status;
    public int employeeCount;
    public BigDecimal gross;
    public BigDecimal net;
    public BigDecimal employerCost;
    public BigDecimal epfTotal;
    public BigDecimal perkesoTotal;
    public BigDecimal pcbTotal;
    public BigDecimal hrdTotal;
    public int openFlags;
    public String lockedBy;
    public Instant lockedAt;
    public Instant createdAt = Instant.now();
}
