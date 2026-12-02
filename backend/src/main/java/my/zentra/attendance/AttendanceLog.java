package my.zentra.attendance;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "attendance_logs")
public class AttendanceLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long employeeId;
    public LocalDate workDate;
    public Instant clockIn;
    public Instant clockOut;
    public String source;
    public String location;
}
