package com.codelens.qa;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ConversationRow(UUID id, UUID repoId, String title, OffsetDateTime createdAt) {}
