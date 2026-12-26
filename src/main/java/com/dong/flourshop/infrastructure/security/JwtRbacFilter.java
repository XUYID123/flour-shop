package com.dong.flourshop.infrastructure.security;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.auth.UserPermissionSnapshot;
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
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 单体 JWT 验签与动态 RBAC 鉴权过滤器：
 * 白名单路径直接放行；受保护接口要求唯一 Bearer RS256 Access Token，通过 RBAC 校验后写入 AuthIdentity。
 */
public class JwtRbacFilter extends OncePerRequestFilter {
    private final JwtTokenService jwtTokenService;
    private final RbacPermissionService permissionService;
    private final RbacPolicyEvaluator policyEvaluator;
    private final ObjectMapper objectMapper;
    private final int maxTokenLength;

    public JwtRbacFilter(JwtTokenService jwtTokenService, RbacPermissionService permissionService,
                         RbacPolicyEvaluator policyEvaluator, ObjectMapper objectMapper, int maxTokenLength) {
        this.jwtTokenService = jwtTokenService;
        this.permissionService = permissionService;
        this.policyEvaluator = policyEvaluator;
        this.objectMapper = objectMapper;
        this.maxTokenLength = maxTokenLength;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String method = request.getMethod();
        String uri = request.getRequestURI();
        if (policyEvaluator.isWhitelisted(method, uri)) {
            attachOptionalIdentity(request);
            chain.doFilter(request, response);
            return;
        }
        try {
            String bearer = extractSingleBearer(request);
            JwtTokenService.TokenIdentity verified = jwtTokenService.parseAccessToken(bearer);
            UserPermissionSnapshot snapshot = permissionService.loadPermissions(verified.userId());
            if (!policyEvaluator.isAllowed(snapshot, method, uri)) {
                writeError(request, response, ErrorCode.FORBIDDEN);
                return;
            }
            AuthIdentity identity = new AuthIdentity(verified.userId(), verified.username(), snapshot.permissions());
            request.setAttribute(AuthIdentity.REQUEST_ATTRIBUTE, identity);
        } catch (BusinessException error) {
            writeError(request, response, error.getCode(), error.getBusinessCode(), error.getMessage());
            return;
        }
        chain.doFilter(request, response);
    }

    private void attachOptionalIdentity(HttpServletRequest request) {
        try {
            var headerEnum = request.getHeaders(HttpHeaders.AUTHORIZATION);
            List<String> headers = headerEnum == null ? List.of() : Collections.list(headerEnum);
            if (headers.size() != 1) {
                return;
            }
            String value = headers.get(0);
            if (value == null || value.length() > maxTokenLength
                    || !value.toLowerCase(Locale.ROOT).startsWith("bearer ")) {
                return;
            }
            JwtTokenService.TokenIdentity verified = jwtTokenService.parseAccessToken(value.substring(7));
            UserPermissionSnapshot snapshot = permissionService.loadPermissions(verified.userId());
            if (snapshot.enabled()) {
                request.setAttribute(AuthIdentity.REQUEST_ATTRIBUTE,
                        new AuthIdentity(verified.userId(), verified.username(), snapshot.permissions()));
            }
        } catch (BusinessException ignored) {
            // Whitelisted endpoints remain publicly accessible even if an optional token expired or is malformed.
        }
    }

    private String extractSingleBearer(HttpServletRequest request) {
        var headerEnum = request.getHeaders(HttpHeaders.AUTHORIZATION);
        List<String> headers = headerEnum == null ? List.of() : Collections.list(headerEnum);
        if (headers.size() != 1) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        String value = headers.get(0);
        if (value == null || value.length() > maxTokenLength
                || !value.toLowerCase(Locale.ROOT).startsWith("bearer ")) {
            throw new BusinessException(ErrorCode.INVALID_ACCESS_TOKEN);
        }
        return value.substring(7);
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
}
