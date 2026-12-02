package my.zentra.company;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "companies")
public class Company {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public String name;
    public String ssmNo;
    public String epfNo;
    public String socsoCode;
    public String lhdnNo;
    public boolean hrdRegistered;
    public int payDay;
    public String state;
    public Instant createdAt = Instant.now();
}
