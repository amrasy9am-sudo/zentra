package my.zentra.helpdesk;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "tickets")
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String number;
    public Long requesterEmployeeId;
    public Long assigneeUserId;
    public Long categoryId;
    public String subject;
    public String priority;
    public String status;
    public Instant slaDueAt;
    public Instant firstResponseAt;
    public Instant resolvedAt;
    public String linkedType;
    public Long linkedId;
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
}
