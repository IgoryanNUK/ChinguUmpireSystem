package ru.cus.server;

import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import java.net.InetAddress;

@Component
final class DiscoveryLifecycle {
    private DiscoveryResponder responder;
    @EventListener(ApplicationReadyEvent.class)
    synchronized void ready(ApplicationReadyEvent event) {
        var env = event.getApplicationContext().getEnvironment();
        if (!env.getProperty("CUS_DISCOVERY_ENABLED", Boolean.class, true)) return;
        if (!(event.getApplicationContext() instanceof ServletWebServerApplicationContext web)) return;
        try {
            InetAddress bind = InetAddress.getByName(env.getProperty("server.address", "127.0.0.1"));
            // Local-only server is reached directly, not advertised.
            if (bind.isLoopbackAddress() || !(bind instanceof java.net.Inet4Address)) return;
            responder = new DiscoveryResponder(bind, web.getWebServer().getPort(), DiscoveryResponder.PORT);
        } catch (Exception ex) {
            LoggerFactory.getLogger(getClass()).warn("UDP discovery unavailable; manual HTTP connection remains available: {}", ex.getClass().getSimpleName());
        }
    }
    @PreDestroy synchronized void stop() { if (responder != null) responder.close(); }
}
