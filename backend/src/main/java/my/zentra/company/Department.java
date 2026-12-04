package my.zentra.company;

import jakarta.persistence.*;

@Entity
@Table(name = "departments")
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String name;
    public Long headEmployeeId;
    /** Minimum share of the department at work on a working day, in percent. */
    public int minCoverPct = 60;
}
