package com.codelens.usage;

import com.codelens.auth.CurrentUserProvider;
import com.codelens.common.config.CodeLensProperties;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own usage: today against the limits, plus a daily history (UTC days). */
@RestController
@RequestMapping("/api/usage")
public class UsageController {

    public record Limits(int maxQuestionsPerDay, long maxTokensPerDay, int maxReposPerUser) {}

    public record UsageResponse(Limits limits, UsageRepository.Day today, int repoCount, List<UsageRepository.Day> daily) {}

    private final CurrentUserProvider currentUser;
    private final UsageRepository usage;
    private final CodeLensProperties props;

    public UsageController(CurrentUserProvider currentUser, UsageRepository usage, CodeLensProperties props) {
        this.currentUser = currentUser;
        this.usage = usage;
        this.props = props;
    }

    @GetMapping
    public UsageResponse get(@RequestParam(name = "days", defaultValue = "30") int days) {
        UUID userId = currentUser.currentUserId();
        int d = Math.min(90, Math.max(1, days));
        CodeLensProperties.Limits l = props.limits();
        return new UsageResponse(new Limits(l.maxQuestionsPerDay(), l.maxTokensPerDay(), l.maxReposPerUser()),
                usage.today(userId), usage.countRepos(userId), usage.daily(userId, d));
    }
}
