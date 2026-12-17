package com.codelens.repo;

import com.codelens.ingestion.JobResponse;

/** Repository state plus its latest indexing job (null if none). */
public record IndexStatusResponse(String status, String errorMessage, JobResponse job) {}
