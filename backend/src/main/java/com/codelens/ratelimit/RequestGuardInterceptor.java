package com.codelens.ratelimit;

import com.codelens.auth.CurrentUserProvider;
import com.codelens.common.config.CodeLensProperties;
import com.codelens.observability.AppMetrics;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import com.codelens.common.error.RateLimitedException;

/**
 * Runs after authentication for every /api call: puts the user id into the log context and applies the per-user
 * rate limit for the kind of request (asking a question, changing something, reading). Auth endpoints are limited
 * inside AuthController, per client address, because there is no user yet.
 */
@Component
public class RequestGuardInterceptor implements HandlerInterceptor {

    public static final String MDC_USER = "userId";

    private final CurrentUserProvider currentUser;
    private final RateLimiter limiter;
    private final CodeLensProperties.Limits limits;
    private final AppMetrics metrics;

    public RequestGuardInterceptor(CurrentUserProvider currentUser, RateLimiter limiter, CodeLensProperties props,
                                   AppMetrics metrics) {
        this.currentUser = currentUser;
        this.limiter = limiter;
        this.limits = props.limits();
        this.metrics = metrics;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        // The container re-dispatches finished SSE streams; that second pass has no security context and must not count.
        if (req.getDispatcherType() != DispatcherType.REQUEST) {
            return true;
        }
        RequestCategory category = RequestCategory.of(req.getMethod(), req.getRequestURI());
        if (category == RequestCategory.NONE) {
            return true;
        }
        UUID user = currentUser.currentUserId();
        MDC.put(MDC_USER, user.toString());
        int perMinute = switch (category) {
            case ASK -> limits.askPerMinute();
            case WRITE -> limits.writePerMinute();
            default -> limits.readPerMinute();
        };
        long wait = limiter.tryAcquire(category.name().toLowerCase() + ":" + user, perMinute);
        if (wait > 0) {
            metrics.rateLimited(category.name().toLowerCase());
            throw new RateLimitedException("RATE_LIMITED", "Too many requests. Try again in " + wait + " seconds.", wait);
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        MDC.remove(MDC_USER);
    }
}
