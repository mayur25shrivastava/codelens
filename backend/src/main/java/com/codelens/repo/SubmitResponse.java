package com.codelens.repo;

import com.codelens.ingestion.JobResponse;

/** Returned (202) when a repository is registered or re-indexed: the repo and the queued job. */
public record SubmitResponse(RepoResponse repo, JobResponse job) {}
