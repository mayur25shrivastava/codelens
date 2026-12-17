package com.codelens.ingestion;

import com.codelens.repo.NormalizedRepoUrl;

/** Fetches a repository into a temp directory. Tests substitute a fake that copies a local fixture. */
public interface RepoCloner {
    ClonedRepo clone(NormalizedRepoUrl url);
}
