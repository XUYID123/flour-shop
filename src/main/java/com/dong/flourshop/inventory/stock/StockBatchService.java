package com.dong.flourshop.inventory.stock;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.service.SkuService;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;

/**
 * 批次入库用例：在写事务外通过 product.SkuService 校验保质期；
 * 事务内以 stock_batch_receipt 唯一键串行化幂等，先更新 sku_stock 再写 stock_batch 与流水。
 */
@Service
public class StockBatchService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final StockBatchStore store;
    private final SkuService skuService;
    private final TransactionTemplate transaction;

    public StockBatchService(StockBatchStore store, SkuService skuService, PlatformTransactionManager manager) {
        this.store = store;
        this.skuService = skuService;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setTimeout(5);
    }

    @BizLog(action = "STOCK_BATCH_RECEIVE", bizId = "#result.batch.batchId")
    public Receipt receive(long actor, String key, StockBatchInput input) {
        long skuId;
        LocalDate made;
        LocalDate expiry;
        try {
            skuId = Long.parseLong(input.skuId());
            made = LocalDate.parse(input.manufacturedOn());
            expiry = LocalDate.parse(input.expiresOn());
        } catch (NumberFormatException | DateTimeParseException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        String hash = sha256(skuId + ":" + input.warehouseId() + ":" + input.batchNo().length()
                + ":" + input.batchNo() + ":" + made + ":" + expiry + ":" + input.quantity());
        try {
            var existing = store.findRequest(actor, key);
            if (existing != null) {
                return replay(existing, hash);
            }

            var today = LocalDate.now(BUSINESS_ZONE);
            if (made.isBefore(LocalDate.of(1000, 1, 1)) || made.isAfter(today) || !expiry.isAfter(today)) {
                throw new BusinessException(ErrorCode.INVALID_BATCH_DATES);
            }
            if (expiry.isAfter(made.plusDays(skuService.shelfLifeDays(skuId)))) {
                throw new BusinessException(ErrorCode.INVALID_BATCH_DATES);
            }

            return transaction.execute(status -> insert(actor, key, hash, input, skuId, made, expiry));
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException | CannotCreateTransactionException failure) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, failure);
        }
    }

    private Receipt insert(long actor, String key, String hash, StockBatchInput input,
                           long skuId, LocalDate made, LocalDate expiry) {
        store.claimRequest(actor, key, hash);
        var claimed = store.lockRequest(actor, key);
        if (claimed == null) {
            throw new IllegalStateException("Missing claimed stock receipt");
        }
        if (claimed.batchId() != null) {
            return replay(claimed, hash);
        }

        store.addSkuStock(skuId, input.warehouseId(), input.quantity());
        final long batchId;
        try {
            batchId = store.insertBatch(skuId, input.warehouseId(), input.batchNo(), made, expiry, input.quantity());
        } catch (DuplicateKeyException duplicateBatch) {
            throw new BusinessException(ErrorCode.STOCK_BATCH_EXISTS);
        }
        store.insertLedger(batchId, actor, input.quantity());
        store.completeRequest(actor, key, batchId);
        return new Receipt(StockBatch.received(batchId, skuId, input.warehouseId(), input.batchNo(),
                made.toString(), expiry.toString(), input.quantity()), false);
    }

    private Receipt replay(StockBatchStore.ReceiptBinding binding, String hash) {
        if (!binding.requestHash().equals(hash)) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
        var original = store.loadInitialBatch(binding.batchId());
        if (original == null) {
            throw new IllegalStateException("Missing stock receipt batch");
        }
        return new Receipt(original, true);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    public record Receipt(StockBatch batch, boolean replayed) { }
}
