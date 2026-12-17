package com.codelens.ingestion;

import com.codelens.chunking.Chunker;
import com.codelens.chunking.CodeChunk;
import com.codelens.ingestion.FileChunkRepository.ChunkToStore;
import com.codelens.llm.EmbeddingBatcher;
import com.codelens.repo.NormalizedRepoUrl;
import com.codelens.repo.RepoRepository;
import com.codelens.repo.RepoRow;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * clone -> scan -> plan -> chunk + embed + store per file (Phase 5: run from a background job, incremental).
 *
 * <p>Embedding calls happen OUTSIDE database transactions so a slow provider never holds a connection.
 * Each file (row + its chunks) is stored in its own short transaction. On any failure the repo's partial
 * data is removed and the repo is marked FAILED, so a half-indexed repo is never queryable.
 */
@Component
public class IngestionPipeline {

    private static final Logger log = LoggerFactory.getLogger(IngestionPipeline.class);

    /**
     * @param fileCount total indexed files after the run; chunkCount likewise
     * @param filesIndexed files embedded in this run (new or changed, or all in a full run)
     */
    public record Result(int fileCount, int chunkCount, int filesIndexed, int filesUnchanged, int filesRemoved,
                         boolean incremental) {}

    private final RepoCloner cloner;
    private final RepoScanner scanner;
    private final Chunker chunker;
    private final EmbeddingBatcher embeddings;
    private final RepoRepository repos;
    private final FileChunkRepository store;
    private final TransactionTemplate tx;
    private final boolean embeddingHeader;

    @org.springframework.beans.factory.annotation.Autowired
    public IngestionPipeline(
            RepoCloner cloner,
            RepoScanner scanner,
            Chunker chunker,
            EmbeddingBatcher embeddings,
            RepoRepository repos,
            FileChunkRepository store,
            TransactionTemplate tx) {
        this(cloner, scanner, chunker, embeddings, repos, store, tx, true);
    }

    /** {@code embeddingHeader=false} is only for the eval harness (header on/off comparison). */
    public IngestionPipeline(
            RepoCloner cloner,
            RepoScanner scanner,
            Chunker chunker,
            EmbeddingBatcher embeddings,
            RepoRepository repos,
            FileChunkRepository store,
            TransactionTemplate tx,
            boolean embeddingHeader) {
        this.embeddingHeader = embeddingHeader;
        this.cloner = cloner;
        this.scanner = scanner;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.repos = repos;
        this.store = store;
        this.tx = tx;
    }

    /** Which mode a run would use. Incremental only when nothing about how vectors were made has changed. */
    boolean canRunIncrementally(RepoRow repo, boolean force) {
        return !force
                && "READY".equals(repo.status())
                && repo.lastIndexedCommitSha() != null
                && embeddings.modelName().equals(repo.embeddingModel())
                && store.chunkerVersions(repo.id()).stream().allMatch(chunker.version()::equals);
    }

    public Result run(UUID repoId, NormalizedRepoUrl url, boolean force, ProgressListener progress,
                      java.util.function.Consumer<String> modeSink) {
        long t0 = System.nanoTime();
        RepoRow repo = repos.findById(repoId).orElseThrow(() ->
                new com.codelens.common.error.CodeLensException(404, "NOT_FOUND", "Repository not found."));
        boolean incremental = canRunIncrementally(repo, force);
        modeSink.accept(incremental ? "INCREMENTAL" : "FULL");
        try {
            if (!incremental) {
                // Old vectors from another model/chunker are not comparable, so the repo is unusable until this finishes.
                repos.markIndexing(repoId, embeddings.modelName());
                store.deleteAllForRepo(repoId);
            }
            progress.stage(Stage.CLONING);
            try (ClonedRepo clone = cloner.clone(url)) {
                progress.stage(Stage.SCANNING);
                RepoScanner.ScanResult scan = scanner.scan(clone.dir());
                log.info("Scanned {}: {} files accepted, skipped={}", url.url(), scan.files().size(), scan.skipped());

                Map<String, String> existing = incremental ? store.fileHashes(repoId) : Map.of();
                ReindexPlan plan = ReindexPlanner.plan(existing, scan.files(), incremental);

                progress.stage(Stage.EMBEDDING);
                int total = plan.toIndex().size();
                progress.files(0, total);
                int done = 0;
                for (ScannedFile file : plan.toIndex()) {
                    indexFile(repoId, file);
                    progress.files(++done, total);
                }
                for (String path : plan.toDelete()) {
                    store.deleteFileByPath(repoId, path);
                }

                progress.stage(Stage.FINALIZING);
                int fileCount = store.countFiles(repoId);
                int chunkCount = store.countChunks(repoId);
                repos.markReady(repoId, clone.commitSha(), clone.defaultBranch(), fileCount, chunkCount);
                log.info("Indexed {} in {} ms ({}): {} indexed, {} unchanged, {} removed, {} files / {} chunks total",
                        url.url(), (System.nanoTime() - t0) / 1_000_000, incremental ? "incremental" : "full", total,
                        plan.unchanged(), plan.toDelete().size(), fileCount, chunkCount);
                return new Result(fileCount, chunkCount, total, plan.unchanged(), plan.toDelete().size(), incremental);
            }
        } catch (IOException e) {
            fail(repoId, incremental, "Could not read the cloned repository.");
            throw new com.codelens.common.error.CodeLensException(500, "INTERNAL_ERROR", "Indexing failed.");
        } catch (com.codelens.common.error.CodeLensException e) {
            fail(repoId, incremental, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            log.error("Indexing {} failed", url.url(), e);
            fail(repoId, incremental, "Indexing failed unexpectedly.");
            throw e;
        }
    }

    /** Replaces one file and its chunks atomically; embedding happens before the transaction opens. */
    private void indexFile(UUID repoId, ScannedFile file) {
        List<CodeChunk> chunks = chunker.chunk(file.path(), file.language(), file.content());
        List<ChunkToStore> toStore = new ArrayList<>(chunks.size());
        if (!chunks.isEmpty()) {
            List<String> texts = new ArrayList<>(chunks.size());
            for (CodeChunk c : chunks) {
                texts.add(EmbeddingTextBuilder.build(file.path(), file.language(), c, embeddingHeader));
            }
            List<float[]> vectors = embeddings.embedAll(texts); // network call, no transaction open
            for (int i = 0; i < chunks.size(); i++) {
                CodeChunk c = chunks.get(i);
                toStore.add(new ChunkToStore(c.startLine(), c.endLine(), c.content(), c.symbolName(), c.symbolType(),
                        ContentHasher.sha256Hex(texts.get(i)), vectors.get(i)));
            }
        }
        tx.executeWithoutResult(status -> {
            store.deleteFileByPath(repoId, file.path());
            if (toStore.isEmpty()) {
                return; // nothing to search in this file (e.g. empty), so it is not indexed
            }
            UUID fileId = store.insertFile(repoId, file);
            store.insertChunks(repoId, fileId, file.language(), chunker.version(), toStore);
        });
    }

    /**
     * A failed first/full index leaves nothing queryable (data removed, repo FAILED). A failed incremental run keeps
     * the previous index: each file was replaced atomically, so every file is still internally consistent.
     */
    private void fail(UUID repoId, boolean incremental, String message) {
        try {
            if (incremental) {
                repos.markReindexFailed(repoId, "Re-index failed: " + message);
            } else {
                store.deleteAllForRepo(repoId);
                repos.markFailed(repoId, message);
            }
        } catch (RuntimeException e) {
            log.error("Could not record failure for repo {}", repoId, e);
        }
    }
}
