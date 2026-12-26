package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.ServletResultCodes;
import com.dong.flourshop.common.result.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Servlet 防刷过滤器：先检查通用额度 all，再按 order 叠加所有命中的专项策略（注册/登录/刷新等）。
 */
public class AntiAbuseFilter extends OncePerRequestFilter {
    private final ClientIpResolver ipResolver;
    private final RedisAbuseLimiter limiter;
    private final ObjectMapper objectMapper;
    private final AbusePolicy generalPolicy;
    private final List<CompiledPolicy> policies;

    public AntiAbuseFilter(ClientIpResolver ipResolver, RedisAbuseLimiter limiter,
                           ObjectMapper objectMapper, SecurityProperties.AntiAbuse config) {
        this.ipResolver = ipResolver;
        this.limiter = limiter;
        this.objectMapper = objectMapper;
        this.generalPolicy = new AbusePolicy("all", config.requestsPerWindow());
        this.policies = config.policies().entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, SecurityProperties.PolicyRule>>comparingInt(e -> e.getValue().order())
                        .thenComparing(Map.Entry::getKey))
                .map(entry -> compile(entry.getKey(), entry.getValue()))
                .toList();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String clientIp = ipResolver.resolve(request);
        List<AbusePolicy> plan = resolvePlan(request.getMethod(), request.getRequestURI());
        try {
            for (AbusePolicy policy : plan) {
                RedisAbuseLimiter.Decision decision = limiter.check(policy.name(), clientIp, policy.limit());
                if (!decision.allowed()) {
                    response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1L, decision.retryAfterSeconds())));
                    writeError(request, response, ErrorCode.RATE_LIMITED);
                    return;
                }
            }
        } catch (BusinessException error) {
            writeError(request, response, error.getCode(), error.getBusinessCode(), error.getMessage());
            return;
        }
        chain.doFilter(request, response);
    }

    List<AbusePolicy> resolvePlan(String method, String uri) {
        PathContainer path = RbacPolicyEvaluator.parsePath(uri);
        List<AbusePolicy> selected = new ArrayList<>();
        selected.add(generalPolicy);
        for (CompiledPolicy policy : policies) {
            if (policy.matches(method, path)) {
                selected.add(policy.policy());
            }
        }
        return List.copyOf(selected);
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
            throws IOException {
        writeError(request, response, errorCode.getHttpStatus(), errorCode.name(), errorCode.getMessage());
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response,
                            int status, String code, String message) throws IOException {
        ServletResultCodes.record(request, code);
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.fail(code, message));
    }

    private static CompiledPolicy compile(String name, SecurityProperties.PolicyRule rule) {
        if ("all".equals(name)) {
            throw new IllegalArgumentException("Policy name 'all' is reserved");
        }
        List<PathPattern> patterns = rule.paths().stream()
                .map(RbacPolicyEvaluator::normalizePath)
                .map(PathPatternParser.defaultInstance::parse)
                .toList();
        return new CompiledPolicy(new AbusePolicy(name, rule.limit()), rule.methods(), patterns);
    }

    public record AbusePolicy(String name, int limit) { }

    private record CompiledPolicy(AbusePolicy policy, Set<String> methods, List<PathPattern> patterns) {
        boolean matches(String method, PathContainer path) {
            return (methods.isEmpty() || methods.contains(method))
                    && patterns.stream().anyMatch(pattern -> pattern.matches(path));
        }
    }
}
