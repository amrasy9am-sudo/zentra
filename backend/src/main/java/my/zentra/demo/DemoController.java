package my.zentra.demo;

import my.zentra.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Nightly reset, called by the GitHub Actions schedule with the X-Demo-Reset-Key header. */
@RestController
@RequestMapping("/api/v1/public/demo")
public class DemoController {
    private final DemoDataService demo;
    private final String key;

    public DemoController(DemoDataService demo, @Value("${zentra.demo-reset-key:}") String key) {
        this.demo = demo;
        this.key = key;
    }

    @PostMapping("/reset")
    public Map<String, Object> reset(@RequestHeader(value = "X-Demo-Reset-Key", required = false) String given) {
        if (key == null || key.isBlank() || given == null
                || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(403, "Reset key missing or wrong.");
        }
        long t0 = System.currentTimeMillis();
        demo.reset();
        return Map.of("reset", true, "ms", System.currentTimeMillis() - t0);
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("ready", demo.exists() && !demo.busy());
    }
}
