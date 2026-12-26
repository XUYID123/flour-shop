package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.auth.UserPermissionSnapshot;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.List;
import java.util.Set;

/**
 * 纯内存 RBAC 策略求值器：启动时预编译路径规则，默认拒绝未匹配规则或禁用用户。
 */
public final class RbacPolicyEvaluator {
    private final List<CompiledEndpoint> whitelist;
    private final List<CompiledRule> rules;

    public RbacPolicyEvaluator(List<RbacModels.Endpoint> whitelist, List<RbacModels.Rule> rules) {
        this.whitelist = whitelist == null ? List.of() : whitelist.stream().map(CompiledEndpoint::compile).toList();
        this.rules = rules == null ? List.of() : rules.stream().map(CompiledRule::compile).toList();
    }

    public boolean isWhitelisted(String method, String rawPath) {
        PathContainer path = parsePath(rawPath);
        return whitelist.stream().anyMatch(endpoint -> endpoint.matches(method, path));
    }

    public List<CompiledRule> matchingRules(String method, String rawPath) {
        PathContainer path = parsePath(rawPath);
        return rules.stream().filter(rule -> rule.matches(method, path)).toList();
    }

    public boolean isAllowed(UserPermissionSnapshot snapshot, String method, String rawPath) {
        if (snapshot == null || !snapshot.enabled()) {
            return false;
        }
        List<CompiledRule> matched = matchingRules(method, rawPath);
        if (matched.isEmpty()) {
            return false;
        }
        Set<String> granted = snapshot.permissions();
        return matched.stream().allMatch(rule -> rule.match() == RbacModels.Match.ALL
                ? granted.containsAll(rule.permissions())
                : rule.permissions().stream().anyMatch(granted::contains));
    }

    public static PathContainer parsePath(String rawPath) {
        String normalized = normalizePath(rawPath);
        return PathContainer.parsePath(normalized);
    }

    public static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        String result = path;
        while (result.length() > 1 && result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    public record CompiledEndpoint(Set<String> methods, List<PathPattern> patterns) {
        static CompiledEndpoint compile(RbacModels.Endpoint endpoint) {
            List<PathPattern> compiled = endpoint.paths().stream()
                    .map(RbacPolicyEvaluator::normalizePath)
                    .map(PathPatternParser.defaultInstance::parse)
                    .toList();
            return new CompiledEndpoint(endpoint.methods(), compiled);
        }

        boolean matches(String method, PathContainer path) {
            return methods.contains(method) && patterns.stream().anyMatch(pattern -> pattern.matches(path));
        }
    }

    public record CompiledRule(String id, CompiledEndpoint endpoint, Set<String> permissions, RbacModels.Match match) {
        static CompiledRule compile(RbacModels.Rule rule) {
            return new CompiledRule(rule.id(), CompiledEndpoint.compile(rule.endpoint()), rule.permissions(), rule.match());
        }

        boolean matches(String method, PathContainer path) {
            return endpoint.matches(method, path);
        }
    }
}
