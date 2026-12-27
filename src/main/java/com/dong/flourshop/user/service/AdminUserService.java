package com.dong.flourshop.user.service;

import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/**
 * 商家后台用户/认证查询与客户等级管理服务（仅访问 user 域自有表）。
 */
@Service
public class AdminUserService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcClient jdbc;

    public AdminUserService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public AuthMeView currentUserProfile(long userId, String username, Set<String> permissions) {
        var row = jdbc.sql("""
                SELECT id, username, nickname, phone, status, customer_tier
                FROM user_account
                WHERE id = ?
                """)
                .param(userId)
                .query((rs, i) -> new UserRow(
                        rs.getLong("id"),
                        rs.getString("username"),
                        rs.getString("nickname"),
                        rs.getString("phone"),
                        rs.getString("status"),
                        CustomerTierProvider.normalize(rs.getString("customer_tier"))))
                .optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));

        List<String> roles = jdbc.sql("""
                SELECT r.role_code
                FROM user_role ur
                JOIN `role` r ON r.id = ur.role_id
                WHERE ur.user_id = ? AND r.status = 'ENABLED'
                ORDER BY r.role_code
                """)
                .param(userId)
                .query(String.class)
                .list();

        return new AuthMeView(
                Long.toString(row.id()),
                row.username(),
                row.nickname(),
                maskPhone(row.phone()),
                row.status(),
                row.customerTier(),
                roles,
                permissions.stream().sorted().toList());
    }

    public UserPage listUsers(String keyword, String tier, int page, int size) {
        if (page < 1 || size < 1 || size > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String normalizedTier = null;
        if (tier != null && !tier.isBlank()) {
            String candidate = tier.trim().toUpperCase();
            if (!CustomerTierProvider.VALID_TIERS.contains(candidate)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "无效的客户等级");
            }
            normalizedTier = candidate;
        }
        String search = (keyword == null || keyword.isBlank()) ? null : keyword.strip();
        if (search != null && search.length() > 50) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (normalizedTier != null) {
            where.append(" AND u.customer_tier = :tier");
        }
        if (search != null) {
            where.append(" AND (LOCATE(:kw, u.username) > 0 OR LOCATE(:kw, IFNULL(u.nickname, '')) > 0 OR LOCATE(:kw, IFNULL(u.phone, '')) > 0)");
        }

        var countSpec = jdbc.sql("SELECT COUNT(*) FROM user_account u" + where);
        if (normalizedTier != null) {
            countSpec = countSpec.param("tier", normalizedTier);
        }
        if (search != null) {
            countSpec = countSpec.param("kw", search);
        }
        long total = countSpec.query(Long.class).single();

        int offset = (page - 1) * size;
        var listSpec = jdbc.sql("""
                SELECT u.id, u.username, u.nickname, u.phone, u.status, u.customer_tier, u.created_at,
                       (SELECT GROUP_CONCAT(r.role_code ORDER BY r.role_code SEPARATOR ',')
                        FROM user_role ur JOIN `role` r ON r.id = ur.role_id
                        WHERE ur.user_id = u.id AND r.status = 'ENABLED') AS role_codes
                FROM user_account u
                """ + where + " ORDER BY u.id DESC LIMIT :limit OFFSET :offset")
                .param("limit", size)
                .param("offset", offset);
        if (normalizedTier != null) {
            listSpec = listSpec.param("tier", normalizedTier);
        }
        if (search != null) {
            listSpec = listSpec.param("kw", search);
        }

        List<AdminUserItem> items = listSpec.query((rs, i) -> {
            String codes = rs.getString("role_codes");
            List<String> roles = (codes == null || codes.isBlank()) ? List.of() : List.of(codes.split(","));
            Timestamp created = rs.getTimestamp("created_at");
            return new AdminUserItem(
                    Long.toString(rs.getLong("id")),
                    rs.getString("username"),
                    rs.getString("nickname"),
                    maskPhone(rs.getString("phone")),
                    rs.getString("status"),
                    CustomerTierProvider.normalize(rs.getString("customer_tier")),
                    roles,
                    created == null ? null : OffsetDateTime.ofInstant(created.toInstant(), BUSINESS_ZONE));
        }).list();

        return new UserPage(items, page, size, total);
    }

    @BizLog(action = "USER_TIER_UPDATE", bizId = "#p0")
    public AdminUserItem updateTier(long userId, String tier) {
        if (userId <= 0 || tier == null || !CustomerTierProvider.VALID_TIERS.contains(tier.trim().toUpperCase())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "客户等级必须为 RETAIL / VIP / WHOLESALE");
        }
        String normalized = tier.trim().toUpperCase();
        int updated = jdbc.sql("UPDATE user_account SET customer_tier = ? WHERE id = ?")
                .params(normalized, userId)
                .update();
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return jdbc.sql("""
                SELECT u.id, u.username, u.nickname, u.phone, u.status, u.customer_tier, u.created_at
                FROM user_account u WHERE u.id = ?
                """)
                .param(userId)
                .query((rs, i) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new AdminUserItem(
                            Long.toString(rs.getLong("id")),
                            rs.getString("username"),
                            rs.getString("nickname"),
                            maskPhone(rs.getString("phone")),
                            rs.getString("status"),
                            CustomerTierProvider.normalize(rs.getString("customer_tier")),
                            List.of(),
                            created == null ? null : OffsetDateTime.ofInstant(created.toInstant(), BUSINESS_ZONE));
                })
                .single();
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private record UserRow(long id, String username, String nickname, String phone, String status, String customerTier) { }

    public record AuthMeView(String userId, String username, String nickname, String phone,
                             String status, String customerTier, List<String> roles, List<String> permissions) { }

    public record AdminUserItem(String userId, String username, String nickname, String phone,
                                String status, String customerTier, List<String> roles, OffsetDateTime createdAt) { }

    public record UserPage(List<AdminUserItem> items, int page, int size, long total) { }
}
