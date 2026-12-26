package com.dong.flourshop.infrastructure.security;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Set;

/**
 * 单体 RBAC 路径规则与权限快照模型。
 */
public final class RbacModels {
    private RbacModels() { }

    public record Endpoint(
            @NotEmpty Set<@Pattern(regexp = "GET|HEAD|POST|PUT|PATCH|DELETE|OPTIONS|TRACE|CONNECT") String> methods,
            @NotEmpty @Size(max = 30) List<@NotBlank @Pattern(regexp = "/.*") String> paths) {
        public Endpoint {
            methods = methods == null ? Set.of() : Set.copyOf(methods);
            paths = paths == null ? List.of() : List.copyOf(paths);
        }
    }

    public record Rule(
            @NotBlank @Size(max = 64) String id,
            @NotNull @Valid Endpoint endpoint,
            @NotEmpty @Size(max = 128) Set<@Pattern(regexp = "[A-Za-z0-9:_-]{1,128}") String> permissions,
            @NotNull Match match) {
        public Rule {
            permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
            match = match == null ? Match.ALL : match;
        }
    }

    public enum Match { ALL, ANY }
}
