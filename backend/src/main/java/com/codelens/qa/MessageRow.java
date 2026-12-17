package com.codelens.qa;

import java.time.OffsetDateTime;
import java.util.UUID;

public record MessageRow(
        UUID id,
        String role,
        String content,
        String citationsJson,
        String usageJson,
        Boolean grounded,
        Integer latencyMs,
        String status,
        OffsetDateTime createdAt) {}
