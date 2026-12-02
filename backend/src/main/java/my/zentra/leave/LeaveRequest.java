package my.zentra.leave;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "leave_requests")
public class LeaveRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public Long leaveTypeId;
    public LocalDate startDate;
    public LocalDate endDate;
    public BigDecimal days;
    public String reason;
    public String status;
    public String approverName;
    public String comment;
    public Instant decidedAt;
    public Instant createdAt = Instant.now();
}
