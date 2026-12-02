package my.zentra.leave;

import jakarta.persistence.*;

@Entity
@Table(name = "leave_types")
public class LeaveType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String code;
    public String name;
    public int daysPerYear;
    public boolean paid;
    public boolean needsDocument;
}
