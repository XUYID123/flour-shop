package com.dong.flourshop.product.cache;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商品详情缓存失效待办登记器：与业务写入同事务提交，回滚时同步回滚。
 * 销售状态变更采用双删（立即 + 延迟 1 秒）缓解并发旧值回填。
 */
@Component
public class ProductCacheInvalidationOutbox {
    public enum Type { SALE_STATUS, SKU_CHANGE }

    private final JdbcTemplate jdbc;

    public ProductCacheInvalidationOutbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(long productId, Type type) {
        String key = ProductCacheKeys.detail(productId);
        if (type == Type.SALE_STATUS) {
            jdbc.update("""
                    INSERT INTO cache_invalidation(cache_key, type, execute_at)
                    VALUES (?, ?, NOW(3)), (?, ?, NOW(3) + INTERVAL 1 SECOND)
                    """, key, type.name(), key, type.name());
        } else {
            jdbc.update("""
                    INSERT INTO cache_invalidation(cache_key, type, execute_at)
                    VALUES (?, ?, NOW(3))
                    """, key, type.name());
        }
    }
}
