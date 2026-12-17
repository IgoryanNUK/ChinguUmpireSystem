package ru.cus.server;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only enabled for a process launched by the local manager. No tournament role grants this right. */
@RestController
@ConditionalOnProperty(name="cus.local-control.enabled", havingValue="true")
final class LocalShutdownController {
    private final ConfigurableApplicationContext context;
    private final String secret;
    private final AtomicBoolean stopping = new AtomicBoolean();
    LocalShutdownController(ConfigurableApplicationContext context) {
        this.context = context;
        secret = System.getenv("CUS_LOCAL_CONTROL_TOKEN");
        if (secret == null || !secret.matches("[a-f0-9]{64}")) throw new IllegalStateException("Missing local control token");
    }
    @PostMapping("/api/v1/local-control/stop")
    ResponseEntity<Void> stop(HttpServletRequest request, @RequestHeader(value="X-CUS-Local-Control", required=false) String token) {
        boolean local;
        try { local = InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress(); }
        catch (Exception ex) { local = false; }
        // Forwarded headers are not accepted as authentication. Default server config has no proxy.
        if (!local || token == null || token.length() != 64 || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.US_ASCII), token.getBytes(StandardCharsets.US_ASCII)))
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (stopping.compareAndSet(false, true)) Thread.ofPlatform().name("cus-local-shutdown").start(() -> {
            try { Thread.sleep(400); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            context.close();
        });
        return ResponseEntity.accepted().build();
    }
}
