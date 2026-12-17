package com.codelens.usage;

import com.codelens.common.config.CodeLensProperties;
import com.codelens.common.error.ApiException;
import com.codelens.common.error.RateLimitedException;
import com.codelens.observability.AppMetrics;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Daily (UTC) question and token quotas, and the repository cap, per user. Checked before work starts, so two
 * simultaneous questions can slightly overshoot a quota; it is a cost guard, not an accounting system.
 */
@Service
public class QuotaService {

    private final UsageRepository usage;
    private final CodeLensProperties.Limits limits;
    private final AppMetrics metrics;

    public QuotaService(UsageRepository usage, CodeLensProperties props, AppMetrics metrics) {
        this.usage = usage;
        this.limits = props.limits();
        this.metrics = metrics;
    }

    public void checkCanAsk(UUID userId) {
        if (limits.maxQuestionsPerDay() == 0 && limits.maxTokensPerDay() == 0) {
            return;
        }
        UsageRepository.Day today = usage.today(userId);
        long retry = UtcDay.secondsUntilNext(Instant.now());
        if (limits.maxQuestionsPerDay() > 0 && today.questions() >= limits.maxQuestionsPerDay()) {
            metrics.quotaExceeded("questions");
            throw new RateLimitedException("QUOTA_EXCEEDED", "Daily question limit reached (" + limits.maxQuestionsPerDay()
                    + "). It resets at 00:00 UTC.", retry);
        }
        if (limits.maxTokensPerDay() > 0 && today.inputTokens() + today.outputTokens() >= limits.maxTokensPerDay()) {
            metrics.quotaExceeded("tokens");
            throw new RateLimitedException("QUOTA_EXCEEDED", "Daily token limit reached. It resets at 00:00 UTC.", retry);
        }
    }

    public void checkCanAddRepo(UUID userId) {
        int max = limits.maxReposPerUser();
        if (max > 0 && usage.countRepos(userId) >= max) {
            metrics.quotaExceeded("repos");
            throw new ApiException(HttpStatus.CONFLICT, "REPO_LIMIT_REACHED",
                    "You can have at most " + max + " repositories. Delete one to add another.");
        }
    }
}
