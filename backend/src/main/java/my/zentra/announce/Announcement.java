package my.zentra.announce;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "announcements")
public class Announcement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long companyId;
    public String title;
    public String body;
    public String authorName;
    public boolean requiresAck;
    public boolean pinned;
    public Instant createdAt = Instant.now();
}
