package my.zentra.helpdesk;

import jakarta.persistence.*;

@Entity
@Table(name = "ticket_categories")
public class TicketCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String name;
    public int slaHours;
}
