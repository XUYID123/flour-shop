package com.dong.flourshop.user.wechat;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 生产环境微信 code2Session HTTP 客户端（调用必须在数据库事务外执行）。
 */
public class DefaultWechatAuthClient implements WechatAuthClient {
    private final WechatAuthProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public DefaultWechatAuthClient(WechatAuthProperties properties, ObjectMapper objectMapper) {
        if (properties.appId() == null || properties.appId().isBlank()
                || properties.appSecret() == null || properties.appSecret().isBlank()) {
            throw new IllegalArgumentException("Configure FLOUR_WECHAT_APP_ID and FLOUR_WECHAT_APP_SECRET");
        }
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000, properties.timeoutMs())))
                .build();
    }

    @Override
    public WechatSession exchangeCode(String code) {
        String baseUrl = properties.apiBaseUrl().replaceAll("/+$", "");
        String uri = baseUrl + "/sns/jscode2session?appid=" + encode(properties.appId())
                + "&secret=" + encode(properties.appSecret())
                + "&js_code=" + encode(code)
                + "&grant_type=authorization_code";
        HttpRequest request = HttpRequest.newBuilder(URI.create(uri))
                .timeout(Duration.ofMillis(Math.max(1000, properties.timeoutMs())))
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200 || response.body() == null) {
                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, "微信登录服务暂时不可用");
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (root.has("errcode") && root.get("errcode").asInt(0) != 0) {
                throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "微信登录凭证无效或已过期");
            }
            String openId = root.path("openid").asText("");
            if (openId.isBlank()) {
                throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "微信登录未能获取用户标识");
            }
            String unionId = root.path("unionid").asText(null);
            return new WechatSession(openId, unionId == null || unionId.isBlank() ? null : unionId);
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, interrupted);
        } catch (IOException | RuntimeException ex) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, ex);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
