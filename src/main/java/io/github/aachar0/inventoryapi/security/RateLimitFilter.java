package io.github.aachar0.inventoryapi.security;

import io.github.aachar0.inventoryapi.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stops one address from hammering login and registration. BCrypt is slow on purpose, so a flood of logins would
 * otherwise use up the server's processor. Counting is per address in a fixed window, in memory (each copy of the app
 * counts for itself). A separate lock per USERNAME lives in AuthService.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private record Window(long start, int count) { }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final AppProperties.RateLimit limits;

    public RateLimitFilter(AppProperties props) {
        this.limits = props.rateLimit();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !"POST".equals(request.getMethod()) || !("/api/auth/login".equals(path) || "/api/auth/register".equals(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean login = "/api/auth/login".equals(request.getRequestURI());
        int max = login ? limits.loginPerMinute() : limits.registerPerHour();
        long span = login ? 60_000L : 3_600_000L;
        long now = System.currentTimeMillis();
        String key = (login ? "L:" : "R:") + request.getRemoteAddr();

        if (windows.size() > 20_000) {
            windows.values().removeIf(w -> now - w.start() >= 3_600_000L); // forget old counters
            if (windows.size() > 20_000) {
                windows.clear();
            }
        }
        Window w = windows.merge(key, new Window(now, 1),
                (old, fresh) -> now - old.start() >= span ? fresh : new Window(old.start(), old.count() + 1));

        if (w.count() > max) {
            long wait = Math.max(1, (span - (now - w.start())) / 1000);
            response.setStatus(429);
            response.setHeader("Retry-After", Long.toString(wait));
            response.setContentType("application/problem+json");
            response.getOutputStream().write(("{\"title\":\"Too many requests\",\"status\":429,"
                    + "\"detail\":\"Too many attempts. Wait " + wait + " seconds and try again.\"}").getBytes(StandardCharsets.UTF_8));
            return;
        }
        chain.doFilter(request, response);
    }
}
