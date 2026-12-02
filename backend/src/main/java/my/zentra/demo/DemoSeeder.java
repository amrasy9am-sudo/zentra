package my.zentra.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the public demo tidy without any outside cron: the tenant is seeded on first start, rebuilt when the
 * instance wakes up and the data is more than a day old (free hosting sleeps when idle), and rebuilt at
 * 3 am Malaysia time if the instance happens to be awake.
 */
@Component
public class DemoSeeder {
    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    private final DemoDataService demo;
    private final boolean enabled;

    public DemoSeeder(DemoDataService demo, @Value("${zentra.seed-demo:true}") boolean enabled) {
        this.demo = demo;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (!enabled) return;
        // a low-priority platform thread, so health checks still get CPU on a 0.1 vCPU instance
        Thread.ofPlatform().name("demo-seed").priority(Thread.MIN_PRIORITY).daemon(true).start(() -> {
            try {
                if (!demo.exists()) demo.seedSafely();
                else if (demo.ageHours() >= 24 || demo.attendanceHistoryDays() < DemoDataService.ATTENDANCE_DAYS - 7) demo.reset();
                else log.info("Demo tenant already present");
            } catch (Exception e) {
                log.error("Demo seed failed", e);
            }
        });
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Kuala_Lumpur")
    public void nightly() {
        if (!enabled) return;
        try {
            demo.reset();
        } catch (Exception e) {
            log.error("Nightly demo reset failed", e);
        }
    }
}
