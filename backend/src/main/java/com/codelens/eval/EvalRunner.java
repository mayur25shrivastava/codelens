package com.codelens.eval;

import com.codelens.chunking.Chunker;
import com.codelens.chunking.JavaAstChunker;
import com.codelens.chunking.LineChunker;
import com.codelens.chunking.RoutingChunker;
import com.codelens.auth.DevUserBootstrap;
import com.codelens.common.config.CodeLensProperties;
import com.codelens.ingestion.FileChunkRepository;
import com.codelens.ingestion.IngestionPipeline;
import com.codelens.ingestion.ProgressListener;
import com.codelens.ingestion.RepoScanner;
import com.codelens.llm.ChatMessage;
import com.codelens.llm.EmbeddingBatcher;
import com.codelens.llm.LlmService;
import com.codelens.qa.QaDtos.MessageResponse;
import com.codelens.qa.QaService;
import com.codelens.qa.Citation;
import com.codelens.qa.ConversationRepository;
import com.codelens.repo.NormalizedRepoUrl;
import com.codelens.repo.RepoRepository;
import com.codelens.repo.RepoRow;
import com.codelens.retrieval.KeywordSearch;
import com.codelens.retrieval.RetrievalResult;
import com.codelens.retrieval.Retriever;
import com.codelens.retrieval.VectorSearch;
import com.codelens.usage.PricingService;
import com.codelens.usage.QuotaService;
import com.codelens.usage.UsageRepository;
import com.codelens.observability.AppMetrics;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The only Spring-touching part of the harness (profile {@code eval}). It indexes the pinned checkout once per index
 * profile, runs every configuration over every question, and writes results.json and report.md. All the arithmetic is
 * in the pure classes of this package; this class only calls the real retriever and answer service and records what
 * they return. Exit code 0 even when quality is poor: this measures, it does not gate.
 */
@Component
@Profile("eval")
public class EvalRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);
    private static final long DEFAULT_CALL_THRESHOLD = 50;

    private final Environment env;
    private final ConfigurableApplicationContext ctx;
    private final CodeLensProperties props;
    private final RepoScanner scanner;
    private final EmbeddingBatcher embeddings;
    private final RepoRepository repos;
    private final FileChunkRepository store;
    private final TransactionTemplate tx;
    private final VectorSearch vectorSearch;
    private final KeywordSearch keywordSearch;
    private final LlmService llm;
    private final ConversationRepository conversations;
    private final ObjectMapper json;
    private final QuotaService quotas;
    private final UsageRepository usageLedger;
    private final PricingService pricing;
    private final AppMetrics metrics;

    public EvalRunner(Environment env, ConfigurableApplicationContext ctx, CodeLensProperties props,
                      RepoScanner scanner, EmbeddingBatcher embeddings, RepoRepository repos,
                      FileChunkRepository store, TransactionTemplate tx, VectorSearch vectorSearch,
                      KeywordSearch keywordSearch, LlmService llm, ConversationRepository conversations,
                      ObjectMapper json, QuotaService quotas, UsageRepository usageLedger, PricingService pricing,
                      AppMetrics metrics) {
        this.env = env;
        this.ctx = ctx;
        this.props = props;
        this.scanner = scanner;
        this.embeddings = embeddings;
        this.repos = repos;
        this.store = store;
        this.tx = tx;
        this.vectorSearch = vectorSearch;
        this.keywordSearch = keywordSearch;
        this.llm = llm;
        this.conversations = conversations;
        this.json = json;
        this.quotas = quotas;
        this.usageLedger = usageLedger;
        this.pricing = pricing;
        this.metrics = metrics;
    }

    @Override
    public void run(String... args) {
        int code = 0;
        try {
            execute();
        } catch (Exception e) {
            log.error("Eval failed: {}", e.getMessage(), e);
            code = 1;
        }
        final int exit = code;
        System.exit(SpringApplication.exit(ctx, () -> exit));
    }

    private void execute() throws Exception {
        String renderOnly = env.getProperty("eval.render-only");
        if (renderOnly != null && !renderOnly.isBlank()) {
            Path in = Path.of(renderOnly);
            Path out = in.resolveSibling("report.md");
            Files.writeString(out, ReportRenderer.render(ResultsIO.read(in)), StandardCharsets.UTF_8);
            log.info("Rendered {}", out);
            return;
        }
        Path repoDir = Path.of(require("eval.repo-dir")).toAbsolutePath();
        Path questionsFile = Path.of(env.getProperty("eval.questions", "eval/questions/petclinic.yaml"));
        Path configsFile = Path.of(env.getProperty("eval.configs", "eval/configs/matrix.yaml"));
        Path outRoot = Path.of(env.getProperty("eval.out", "eval/results"));
        boolean answers = flag("eval.answers");
        boolean includeUnverified = flag("eval.include-unverified");
        boolean yes = flag("eval.yes");
        int repeats = Math.max(1, Integer.parseInt(env.getProperty("eval.repeat", "3")));
        String label = env.getProperty("eval.label", "run");

        if (!flag("eval.allow-dirty") && !LocalDirCloner.isClean(repoDir)) {
            throw new IllegalStateException(repoDir + " has uncommitted changes; the result would not match a commit. "
                    + "Commit or reset them (or pass --eval.allow-dirty=true for a throwaway run).");
        }
        String sha = LocalDirCloner.headSha(repoDir);
        List<Question> all = QuestionLoader.load(questionsFile);
        List<EvalConfig> configs = ConfigLoader.load(configsFile);
        List<Question> questions = all.stream().filter(q -> q.verified() || includeUnverified).toList();
        if (questions.isEmpty()) {
            log.warn("No questions to run ({} in the file, {} verified, include-unverified={}). "
                    + "The report will say so; no numbers are produced.", all.size(),
                    all.stream().filter(Question::verified).count(), includeUnverified);
        }
        long calls = EvalPlan.estimateLlmCalls(configs, questions, answers, repeats);
        long threshold = Long.parseLong(env.getProperty("eval.call-threshold", String.valueOf(DEFAULT_CALL_THRESHOLD)));
        log.info("Plan: {} configs x {} questions, answers={}, repeats={} for rewrite/rerank configs. "
                + "Estimated chat-model calls: {}. Embedding calls: indexing each distinct index profile once, plus one per query.",
                configs.size(), questions.size(), answers, repeats, calls);
        if (calls > threshold && !yes) {
            throw new IllegalStateException("This run would make about " + calls + " chat-model calls (threshold " + threshold
                    + "). Re-run with --eval.yes=true to confirm, or lower the plan (fewer configs, repeats, or no answers).");
        }

        UUID userId = DevUserBootstrap.DEV_USER_ID;
        Instant started = Instant.now();
        Map<String, RunResult.IndexInfo> indexes = new LinkedHashMap<>();
        Map<String, UUID> repoIds = new LinkedHashMap<>();
        String repoSlug = slug(repoDir.getFileName().toString());
        boolean reindex = flag("eval.reindex");
        for (EvalConfig c : configs) {
            String key = c.profile().key();
            if (indexes.containsKey(key)) {
                continue;
            }
            UUID id = ensureIndex(userId, repoDir, sha, repoSlug, c, reindex, indexes, repoIds);
            log.info("Index {} ready ({})", key, id);
        }

        List<RunResult.ConfigRun> runs = new ArrayList<>();
        for (EvalConfig c : configs) {
            int reps = c.nondeterministic() ? repeats : 1;
            CodeLensProperties p = withRetrieval(c);
            Retriever retriever = new Retriever(embeddings, vectorSearch, keywordSearch, llm, p);
            QaService qa = answers ? new QaService(conversations, repos, embeddings, retriever, llm, json, tx, p,
                    quotas, usageLedger, pricing, metrics) : null;
            UUID repoId = repoIds.get(c.profile().key());
            List<List<RunResult.QuestionRun>> repeatRuns = new ArrayList<>();
            for (int r = 0; r < reps; r++) {
                List<RunResult.QuestionRun> one = new ArrayList<>();
                for (Question q : questions) {
                    one.add(runQuestion(q, retriever, qa, userId, repoId));
                }
                repeatRuns.add(one);
                log.info("Config {} repeat {}/{} done", c.name(), r + 1, reps);
            }
            runs.add(new RunResult.ConfigRun(c, indexes.get(c.profile().key()), repeatRuns));
        }

        RunResult.Meta meta = new RunResult.Meta(label, "local checkout of " + repoSlug, sha,
                DateTimeFormatter.ISO_INSTANT.format(started), props.embedding().provider(), embeddings.modelName(),
                props.embedding().dimensions(), props.llm().provider(), props.llm().model(), answers, includeUnverified,
                repeats, props.version());
        RunResult result = new RunResult(meta, questions, runs);
        String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(started);
        Path dir = outRoot.resolve(stamp + "-" + slug(label));
        ResultsIO.write(result, dir.resolve("results.json"));
        Files.writeString(dir.resolve("report.md"), ReportRenderer.render(result), StandardCharsets.UTF_8);
        log.info("Wrote {} (results.json, report.md)", dir);
    }

    private UUID ensureIndex(UUID userId, Path repoDir, String sha, String repoSlug, EvalConfig c, boolean reindex,
                             Map<String, RunResult.IndexInfo> indexes, Map<String, UUID> repoIds) {
        EvalConfig.IndexProfile profile = c.profile();
        Chunker chunker = chunkerFor(profile);
        NormalizedRepoUrl url = new NormalizedRepoUrl("eval", repoSlug + "-" + profile.key());
        var existing = repos.findByUserAndUrl(userId, url.url());
        if (existing.isPresent()) {
            RepoRow row = existing.get();
            boolean fresh = "READY".equals(row.status()) && sha.equals(row.lastIndexedCommitSha())
                    && embeddings.modelName().equals(row.embeddingModel());
            if (fresh && !reindex) {
                indexes.put(profile.key(), new RunResult.IndexInfo(profile.key(), true, row.fileCount(),
                        row.chunkCount(), 0, chunker.version()));
                repoIds.put(profile.key(), row.id());
                return row.id();
            }
            repos.deleteForUser(userId, row.id());
        }
        UUID id = repos.insertPending(userId, url);
        IngestionPipeline pipeline = new IngestionPipeline(new LocalDirCloner(repoDir, sha), scanner, chunker,
                embeddings, repos, store, tx, profile.header());
        long t0 = System.nanoTime();
        IngestionPipeline.Result res = pipeline.run(id, url, true, ProgressListener.NONE, mode -> { });
        long secs = (System.nanoTime() - t0) / 1_000_000_000L;
        indexes.put(profile.key(), new RunResult.IndexInfo(profile.key(), false, res.fileCount(), res.chunkCount(),
                secs, chunker.version()));
        repoIds.put(profile.key(), id);
        return id;
    }

    private RunResult.QuestionRun runQuestion(Question q, Retriever retriever, QaService qa, UUID userId, UUID repoId) {
        List<Retrieved> got = List.of();
        long retrievalMs = 0;
        String error = null;
        try {
            List<ChatMessage> history = q.history().stream()
                    .map(t -> new ChatMessage(t.role(), t.content())).toList();
            long t0 = System.nanoTime();
            RetrievalResult rr = retriever.retrieve(repoId, q.text(), history);
            retrievalMs = (System.nanoTime() - t0) / 1_000_000;
            got = rr.chunks().stream().map(c -> new Retrieved(c.path(), c.startLine(), c.endLine())).toList();
        } catch (Exception e) {
            error = "retrieval: " + e.getMessage();
        }
        RunResult.AnswerRun answer = null;
        if (qa != null && error == null) {
            try {
                answer = answer(q, qa, userId, repoId);
            } catch (Exception e) {
                error = "answer: " + e.getMessage();
            }
        }
        return new RunResult.QuestionRun(q.id(), got, retrievalMs, answer, error);
    }

    private RunResult.AnswerRun answer(Question q, QaService qa, UUID userId, UUID repoId) {
        UUID conv = qa.createConversation(userId, repoId, "eval " + q.id()).id();
        try {
            for (Question.ChatTurn t : q.history()) {
                if ("user".equals(t.role())) {
                    qa.ask(userId, conv, t.content()); // replay the earlier turns for real, so history is genuine
                }
            }
            long t0 = System.nanoTime();
            MessageResponse m = qa.ask(userId, conv, q.text());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            List<String> cited = m.citations() == null ? List.of() : m.citations().stream().map(Citation::path).toList();
            var u = m.usage();
            return new RunResult.AnswerRun(Boolean.TRUE.equals(m.grounded()), m.content(), cited,
                    u == null ? 0 : u.inputTokens(), u == null ? 0 : u.outputTokens(), u == null ? 0 : u.costUsd(), ms);
        } finally {
            try {
                qa.delete(userId, conv);
            } catch (RuntimeException e) {
                log.debug("Could not delete eval conversation", e);
            }
        }
    }

    private Chunker chunkerFor(EvalConfig.IndexProfile profile) {
        CodeLensProperties.Chunking c = props.chunking();
        LineChunker line = new LineChunker(c.windowLines(), c.overlapLines(), c.maxChars());
        if (EvalConfig.CHUNKER_LINE.equals(profile.chunker())) {
            return line;
        }
        return new RoutingChunker(new JavaAstChunker(line, c.maxChars(), c.smallMethodLines()), line);
    }

    /** A copy of the loaded properties with only the retrieval settings of this configuration changed. */
    private CodeLensProperties withRetrieval(EvalConfig c) {
        CodeLensProperties.Retrieval r = props.retrieval();
        boolean keywordOnly = "keyword".equals(c.search());
        CodeLensProperties.Retrieval n = new CodeLensProperties.Retrieval(c.k(), r.minSimilarity(), r.contextMaxChars(),
                r.maxQuestionChars(), r.historyMessages(), !"vector".equals(c.search()), r.vectorCandidates(),
                r.keywordCandidates(), r.rrfK(), r.keywordWeight(), c.rewrite(), c.rerank(), r.rerankCandidates(),
                r.rerankSnippetChars(), c.merge(), r.maxMergedChars(), r.historyMaxChars(), keywordOnly);
        return new CodeLensProperties(props.version(), props.auth(), props.embedding(), props.llm(), n,
                props.chunking(), props.ingestion(), props.limits(), props.pricing());
    }

    private String require(String key) {
        String v = env.getProperty(key);
        if (v == null || v.isBlank()) {
            throw new IllegalStateException("Missing --" + key + "=... (use eval/run.sh, which sets it)");
        }
        return v;
    }

    private boolean flag(String key) {
        return Boolean.parseBoolean(env.getProperty(key, "false"));
    }

    private static String slug(String s) {
        String x = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return x.isEmpty() ? "x" : x;
    }
}
