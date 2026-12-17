package com.codelens.health;

import com.codelens.common.config.CodeLensProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lightweight health endpoint for the UI and compose (Actuator remains available for ops). */
@RestController
@RequestMapping("/api")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    public record HealthResponse(String status, String version, String db) {}

    private final JdbcClient jdbc;
    private final CodeLensProperties props;

    public HealthController(JdbcClient jdbc, CodeLensProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    @GetMapping("/health")
    public HealthResponse health() {
        String db = "UP";
        try {
            jdbc.sql("select 1").query(Integer.class).single();
        } catch (Exception e) {
            log.warn("Database health check failed: {}", e.getMessage());
            db = "DOWN";
        }
        return new HealthResponse("UP", props.version(), db);
    }
}
