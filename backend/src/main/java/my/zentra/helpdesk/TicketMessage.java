package my.zentra.helpdesk;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "ticket_messages")
public class TicketMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public Long ticketId;
    public String authorName;
    public String authorRole;
    public String body;
    public boolean internal;
    public Instant createdAt = Instant.now();
}
