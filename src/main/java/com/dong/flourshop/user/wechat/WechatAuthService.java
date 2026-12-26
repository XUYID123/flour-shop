package com.dong.flourshop.user.wechat;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.infrastructure.security.JwtTokenService;
import com.dong.flourshop.infrastructure.security.SecurityProperties;
import com.dong.flourshop.user.auth.RefreshTokenStore;
import com.dong.flourshop.user.config.UserAuthProperties;
import com.dong.flourshop.user.mapper.RoleMapper;
import com.dong.flourshop.user.service.PermissionCacheInvalidator;
import com.dong.flourshop.user.vo.AuthTokensVO;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;

/**
 * 微信小程序登录用例：
 * 1. 事务外调用微信 code2Session 换取 openid；
 * 2. 短事务（READ_COMMITTED）按 uk_user_account_openid 自动建号并绑定默认 USER 角色与权限缓存失效登记；
 * 3. 事务外签发 RS256 Access Token 并写入 Redis Refresh Token，完整复用既有鉴权与 RBAC。
 */
public class WechatAuthService {
    private static final String DEFAULT_ROLE = "USER";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WechatAuthClient wechatClient;
    private final WechatAuthRepository repository;
    private final RoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;
    private final PermissionCacheInvalidator permissionInvalidator;
    private final JwtTokenService jwt;
    private final RefreshTokenStore refresh;
    private final SecurityProperties.Jwt jwtProperties;
    private final UserAuthProperties authProperties;
    private final TransactionTemplate writes;
    private final String unusablePasswordHash;

    public WechatAuthService(WechatAuthClient wechatClient,
                             WechatAuthRepository repository,
                             RoleMapper roleMapper,
                             PasswordEncoder passwordEncoder,
                             PermissionCacheInvalidator permissionInvalidator,
                             JwtTokenService jwt,
                             RefreshTokenStore refresh,
                             SecurityProperties.Jwt jwtProperties,
                             UserAuthProperties authProperties,
                             PlatformTransactionManager transactionManager) {
        this.wechatClient = wechatClient;
        this.repository = repository;
        this.roleMapper = roleMapper;
        this.passwordEncoder = passwordEncoder;
        this.permissionInvalidator = permissionInvalidator;
        this.jwt = jwt;
        this.refresh = refresh;
        this.jwtProperties = jwtProperties;
        this.authProperties = authProperties;
        this.writes = new TransactionTemplate(transactionManager);
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.unusablePasswordHash = passwordEncoder.encode(RefreshTokenStore.newToken());
    }

    @BizLog(action = "AUTH_WECHAT_LOGIN", bizId = "#result.userId")
    public AuthTokensVO login(WechatLoginRequest request) {
        // Strictly execute external HTTP call outside DB transaction.
        WechatSession session = wechatClient.exchangeCode(request.code());
        if (session == null || session.openId() == null || session.openId().isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS, "微信登录凭证无效");
        }

        WechatAuthRepository.Account account = findOrCreate(session, sanitizeNickname(request.nickname()));
        if (!"ENABLED".equals(account.status())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用");
        }

        String access = jwt.generateAccessToken(account.id(), account.username());
        String refreshToken = RefreshTokenStore.newToken();
        refresh.save(account.id(), refreshToken);

        return new AuthTokensVO(
                access,
                refreshToken,
                "Bearer",
                jwtProperties.accessTtl().toSeconds(),
                Math.max(0, authProperties.refreshTtl().toSeconds()),
                Long.toString(account.id()),
                account.username());
    }

    private WechatAuthRepository.Account findOrCreate(WechatSession session, String nickname) {
        try {
            WechatAuthRepository.Account existing = repository.findByOpenId(session.openId());
            if (existing != null) {
                if (existing.unionId() == null && session.unionId() != null) {
                    repository.backfillUnionId(existing.id(), session.unionId());
                }
                return existing;
            }
            return Objects.requireNonNull(writes.execute(status -> {
                Long roleId = roleMapper.findEnabledRoleIdForShare(DEFAULT_ROLE);
                if (roleId == null) {
                    throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
                }
                String username = generateWechatUsername();
                long userId = repository.insertWechatAccount(
                        username, unusablePasswordHash, nickname, session.openId(), session.unionId());
                if (roleMapper.insertUserRole(userId, roleId) != 1) {
                    throw new IllegalStateException("Default USER role assignment failed");
                }
                permissionInvalidator.enqueueUser(userId);
                return new WechatAuthRepository.Account(userId, username, nickname, "ENABLED", session.unionId());
            }));
        } catch (DuplicateKeyException concurrent) {
            // Concurrent first login for the same openid: re-read the committed winner.
            WechatAuthRepository.Account winner = repository.findByOpenId(session.openId());
            if (winner != null) {
                return winner;
            }
            throw new BusinessException(ErrorCode.STATE_CONFLICT, concurrent);
        } catch (DataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    private static String generateWechatUsername() {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return "wx_" + HexFormat.of().formatHex(bytes);
    }

    private static String sanitizeNickname(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
