package com.codelens.repo;

import com.codelens.auth.CurrentUserProvider;
import com.codelens.common.error.ApiException;
import com.codelens.ingestion.IngestionService;
import com.codelens.ingestion.IngestionStatusStreamer;
import com.codelens.ingestion.JobResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Phase 5: submitting or re-indexing returns 202 immediately; indexing runs on a background worker. */
@RestController
@RequestMapping("/api/repos")
public class RepoController {

    private final IngestionService ingestion;
    private final RepoRepository repos;
    private final FileRepository files;
    private final IngestionStatusStreamer statusStreamer;
    private final CurrentUserProvider currentUser;

    public RepoController(IngestionService ingestion, RepoRepository repos, FileRepository files,
                          IngestionStatusStreamer statusStreamer, CurrentUserProvider currentUser) {
        this.ingestion = ingestion;
        this.repos = repos;
        this.files = files;
        this.statusStreamer = statusStreamer;
        this.currentUser = currentUser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SubmitResponse submit(@Valid @RequestBody SubmitRepoRequest request) {
        return toResponse(ingestion.submit(currentUser.currentUserId(), request.url()));
    }

    /** Re-index. Default: only new/changed/removed files. force=true re-embeds everything. */
    @PostMapping("/{id}/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SubmitResponse reindex(@PathVariable UUID id, @RequestBody(required = false) ReindexRequest body) {
        boolean force = body != null && Boolean.TRUE.equals(body.force());
        return toResponse(ingestion.reindex(currentUser.currentUserId(), id, force));
    }

    @GetMapping("/{id}/status")
    public IndexStatusResponse status(@PathVariable UUID id) {
        UUID userId = currentUser.currentUserId();
        RepoRow repo = repos.findForUser(userId, id).orElseThrow(RepoController::notFound);
        return new IndexStatusResponse(repo.status(), repo.errorMessage(),
                ingestion.latestJob(userId, id).map(JobResponse::from).orElse(null));
    }

    @GetMapping(value = "/{id}/status/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter statusStream(@PathVariable UUID id) {
        repos.findForUser(currentUser.currentUserId(), id).orElseThrow(RepoController::notFound); // 404 before streaming
        return statusStreamer.stream(id);
    }

    private static SubmitResponse toResponse(IngestionService.Submitted s) {
        return new SubmitResponse(RepoResponse.from(s.repo()), JobResponse.from(s.job()));
    }

    @GetMapping
    public List<RepoResponse> list() {
        return repos.listForUser(currentUser.currentUserId()).stream().map(RepoResponse::from).toList();
    }

    @GetMapping("/{id}")
    public RepoResponse get(@PathVariable UUID id) {
        return RepoResponse.from(repos.findForUser(currentUser.currentUserId(), id).orElseThrow(RepoController::notFound));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        if (!repos.deleteForUser(currentUser.currentUserId(), id)) {
            throw notFound();
        }
    }

    /** Nested tree of indexed files (the clone is deleted after indexing; this comes from the database). */
    @GetMapping("/{id}/tree")
    public TreeNode tree(@PathVariable UUID id) {
        RepoRow repo = repos.findForUser(currentUser.currentUserId(), id).orElseThrow(RepoController::notFound);
        return FileTreeBuilder.build(files.listEntries(repo.id()));
    }

    @GetMapping("/{id}/files")
    public FileContentResponse file(@PathVariable UUID id, @RequestParam("path") String path) {
        RepoRow repo = repos.findForUser(currentUser.currentUserId(), id).orElseThrow(RepoController::notFound);
        FileRepository.FileContent f = files.find(repo.id(), path)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "File not found in the index."));
        return new FileContentResponse(f.path(), f.language(), f.sizeBytes(), FileTreeBuilder.countLines(f.content()),
                f.content());
    }

    /** Other users' repositories look exactly like missing ones (404, not 403). */
    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Repository not found.");
    }
}
