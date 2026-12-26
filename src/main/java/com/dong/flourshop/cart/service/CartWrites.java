package com.dong.flourshop.cart.service;

import com.dong.flourshop.cart.repository.CartOperationsRepository;
import com.dong.flourshop.cart.repository.CartRepository;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * 统一以 cart_owner(user_id) 行锁串行化同用户购物车写事务，并带一次锁超时/死锁短退避重试。
 */
@Component
public class CartWrites {
    private final CartRepository carts;
    private final CartOperationsRepository operations;
    private final TransactionTemplate transaction;

    public CartWrites(CartRepository carts, CartOperationsRepository operations,
                      PlatformTransactionManager manager) {
        this.carts = carts;
        this.operations = operations;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transaction.setTimeout(1);
    }

    public <T> T execute(long userId, Supplier<T> action) {
        return execute(userId, true, action);
    }

    <T> T execute(long userId, boolean requireActive, Supplier<T> action) {
        long started = System.nanoTime();
        for (int attempt = 0; ; attempt++) {
            try {
                return transaction.execute(status -> {
                    carts.lockOrCreateOwner(userId);
                    if (requireActive && operations.isRetired(userId)) {
                        throw new BusinessException(ErrorCode.FORBIDDEN);
                    }
                    return action.get();
                });
            } catch (TransientDataAccessException contention) {
                if (!isLockFailure(contention)) {
                    throw contention;
                }
                if (attempt != 0 || Duration.ofNanos(System.nanoTime() - started).toMillis() >= 700) {
                    throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, contention);
                }
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(30, 81));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, interrupted);
                }
            }
        }
    }

    private static boolean isLockFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1213)) {
                return true;
            }
        }
        return false;
    }
}
