package my.zentra.documents;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "letters")
public class Letter {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public String kind;
    public String addressee;
    public String purpose;
    public String code;
    public BigDecimal basicSalary;
    public String position;
    public Instant createdAt = Instant.now();
}
