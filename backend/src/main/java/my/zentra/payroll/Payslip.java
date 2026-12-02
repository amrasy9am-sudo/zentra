package my.zentra.payroll;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "payslips")
public class Payslip {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long runId;
    public Long employeeId;
    public String period;
    public BigDecimal basicPaid;
    public BigDecimal gross;
    public BigDecimal epfEe;
    public BigDecimal epfEr;
    public BigDecimal socsoEe;
    public BigDecimal socsoEr;
    public BigDecimal eisEe;
    public BigDecimal eisEr;
    public BigDecimal skbbkEe;
    public BigDecimal pcb;
    public BigDecimal zakat;
    public BigDecimal otherDeductions;
    public BigDecimal totalDeductions;
    public BigDecimal net;
    public BigDecimal hrdLevy;
    public BigDecimal employerCost;
    public BigDecimal pcbNormal;
    public String ruleVersion;
    public String flags;
    public boolean acknowledged;
    public String acknowledgeNote;
    public String itemsJson;
    public String traceJson;
    public String verificationCode;
}
