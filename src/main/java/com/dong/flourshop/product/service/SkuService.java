package com.dong.flourshop.product.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.cache.ProductCacheInvalidationOutbox;
import com.dong.flourshop.product.dto.SkuCreateRequest;
import com.dong.flourshop.product.entity.SkuEntity;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.vo.SkuCreatedVO;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * SKU 管理、公开查询与库存入库所需的保质期元数据端口（shelfLifeDays）。
 */
@Service
public class SkuService {
    private final ProductMapper products;
    private final SkuMapper skus;
    private final ProductCacheInvalidationOutbox invalidations;

    public SkuService(ProductMapper products, SkuMapper skus, ProductCacheInvalidationOutbox invalidations) {
        this.products = products;
        this.skus = skus;
        this.invalidations = invalidations;
    }

    /**
     * 供 inventory 域入库校验保质期使用；允许在商品上架前备货，不要求 SPU 已上架。
     */
    public int shelfLifeDays(long skuId) {
        if (skuId <= 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        final Integer days;
        try {
            days = skus.selectShelfLifeDays(skuId);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException failure) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, failure);
        }
        if (days == null) {
            throw new BusinessException(ErrorCode.SKU_NOT_FOUND);
        }
        return days;
    }

    @BizLog(action = "SKU_DETAIL", bizId = "#result.skuId")
    public SkuCreatedVO detail(String id) {
        if (id == null || !id.matches("[1-9][0-9]{0,18}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        final long skuId;
        try {
            skuId = Long.parseLong(id);
        } catch (NumberFormatException overflow) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        SkuEntity sku;
        try {
            sku = skus.selectVisibleById(skuId);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
        if (sku == null) {
            throw new BusinessException(ErrorCode.SKU_NOT_FOUND);
        }
        return new SkuCreatedVO(
                sku.getId().toString(), sku.getProductId().toString(), sku.getSkuCode(),
                sku.getSpecName(), sku.getWeightGram(), sku.getPriceFen(),
                sku.getEnabled(), null, sku.getVersion());
    }

    @Transactional
    @BizLog(action = "SKU_CREATE", bizId = "#result.skuId")
    public SkuCreatedVO create(SkuCreateRequest request) {
        long productId;
        try {
            productId = Long.parseLong(request.productId());
        } catch (NumberFormatException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        try {
            if (products.selectIdForShare(productId) == null) {
                throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
            }
            var entity = new SkuEntity();
            entity.setProductId(productId);
            entity.setSkuCode(request.skuCode());
            entity.setSpecName(request.specName());
            entity.setWeightGram(request.weightGram());
            entity.setPriceFen(request.priceFen());
            entity.setEnabled(request.enabled());
            if (skus.insert(entity) != 1 || entity.getId() == null) {
                throw new IllegalStateException("SKU insert did not return ID");
            }
            invalidations.enqueue(productId, ProductCacheInvalidationOutbox.Type.SKU_CHANGE);
            return new SkuCreatedVO(
                    entity.getId().toString(), Long.toString(productId), entity.getSkuCode(),
                    entity.getSpecName(), entity.getWeightGram(), entity.getPriceFen(),
                    entity.getEnabled(), null, 1);
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(ErrorCode.SKU_CODE_EXISTS);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }
}
