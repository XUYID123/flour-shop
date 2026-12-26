package com.dong.flourshop.cart.service;

import com.dong.flourshop.cart.cache.CartCacheInvalidation;
import com.dong.flourshop.cart.repository.CartOperationsRepository;
import com.dong.flourshop.cart.repository.CartRepository;
import com.dong.flourshop.common.checkout.CartDeduction;
import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 订单预占成功后扣减购物车（供 order 域在单体内直接调用，按 order_no + fingerprint 幂等）。
 */
@Service
public class CartDeductionService {
    private final CartRepository carts;
    private final CartOperationsRepository operations;
    private final CartCacheInvalidation invalidation;
    private final CartWrites writes;

    public CartDeductionService(CartRepository carts, CartOperationsRepository operations,
                                CartCacheInvalidation invalidation, CartWrites writes) {
        this.carts = carts;
        this.operations = operations;
        this.invalidation = invalidation;
        this.writes = writes;
    }

    public void apply(CartDeduction command) {
        apply(command, command.fingerprint());
    }

    public void apply(CartDeduction command, String fingerprint) {
        long user = Long.parseLong(command.userId());
        CartService.database(() -> writes.execute(user, false, () -> {
            if (operations.isRetired(user)) {
                carts.deleteOwner(user);
                return null;
            }
            String order = command.orderNo().toString();
            try {
                carts.insertDeduction(order, fingerprint);
            } catch (DuplicateKeyException replay) {
                if (!fingerprint.equals(carts.deductionFingerprint(order))) {
                    throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
                }
                if (!operations.hasActivity(user)) {
                    carts.deleteOwner(user);
                }
                return null;
            }
            boolean changed = false;
            for (var item : command.items()) {
                long sku = Long.parseLong(item.skuId());
                int before = carts.quantity(user, sku);
                if (before > 0) {
                    carts.deductQuantity(user, sku, item.quantity());
                    operations.audit(null, user, "ORDER_DEDUCT", sku, before, Math.max(0, before - item.quantity()), order);
                    changed = true;
                }
            }
            if (changed) {
                operations.touchAfterWrite(user);
                invalidation.enqueue(user);
            } else if (!operations.hasActivity(user)) {
                carts.deleteOwner(user);
            }
            return null;
        }));
    }
}
