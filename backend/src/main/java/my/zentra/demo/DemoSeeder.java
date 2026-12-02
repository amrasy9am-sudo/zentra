package my.zentra.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Seeds the demo tenant in the background after start-up, so the health check passes straight away. */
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
        Thread.ofVirtual().name("demo-seed").start(() -> {
            try {
                if (!demo.exists()) demo.seedSafely();
                else log.info("Demo tenant already present");
            } catch (Exception e) {
                log.error("Demo seed failed", e);
            }
        });
    }
}
