package my.zentra.overtime;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "overtime_requests")
public class OvertimeRequest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public LocalDate workDate;
    public BigDecimal hours;
    public String dayType;
    public BigDecimal multiplier;
    public BigDecimal hourlyRate;
    public BigDecimal amount;
    public String reason;
    public String status;
    public String approverName;
    public String comment;
    public Instant decidedAt;
    public String paidPeriod;
    public Instant createdAt = Instant.now();
}
