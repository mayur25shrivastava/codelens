package com.codelens.qa;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AsyncConfig {

    /** One virtual thread per SSE stream (answers, indexing status); blocking JDBC and HTTP calls are cheap on virtual threads. */
    @Bean(name = "streamExecutor", destroyMethod = "shutdownNow")
    ExecutorService streamExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    @Bean(name = "sseHeartbeat", destroyMethod = "shutdownNow")
    ScheduledExecutorService sseHeartbeat() {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sse-heartbeat");
            t.setDaemon(true);
            return t;
        });
    }
}
