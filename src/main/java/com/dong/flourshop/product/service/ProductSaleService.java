package com.dong.flourshop.product.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.cache.ProductCacheInvalidationOutbox;
import com.dong.flourshop.product.dto.ProductSaleStatusRequest;
import com.dong.flourshop.product.mapper.CategoryMapper;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.mapper.SkuMapper;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.dong.flourshop.product.vo.SkuCreatedVO;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 商品上下架状态机：按版本 CAS 更新并同事务登记双删失效任务。
 * 锁顺序固定：先锁 SPU，再 SHARE 锁分类与 SKU，避免与新增 SKU 死锁。
 */
@Service
public class ProductSaleService {
    private final ProductMapper products;
    private final CategoryMapper categories;
    private final SkuMapper skus;
    private final ProductCacheInvalidationOutbox invalidations;

    public ProductSaleService(ProductMapper products, CategoryMapper categories, SkuMapper skus,
                              ProductCacheInvalidationOutbox invalidations) {
        this.products = products;
        this.categories = categories;
        this.skus = skus;
        this.invalidations = invalidations;
    }

    @Transactional
    @BizLog(action = "PRODUCT_SALE_STATUS_CHANGE", bizId = "#p0")
    public ProductCreatedVO changeStatus(String id, ProductSaleStatusRequest request) {
        long productId;
        try {
            if (id == null || !id.matches("[1-9][0-9]{0,18}")) {
                throw new NumberFormatException();
            }
            productId = Long.parseLong(id);
        } catch (NumberFormatException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        try {
            var product = products.selectForUpdate(productId);
            if (product == null) {
                throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND);
            }
            if (!request.expectedVersion().equals(product.getVersion())) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT, "商品版本已变化，请刷新后重试");
            }
            if (request.status() == ProductSaleStatusRequest.SaleStatus.ON_SALE) {
                var category = categories.selectForShare(product.getCategoryId());
                if (category == null) {
                    throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
                }
                if (!Boolean.TRUE.equals(category.getEnabled())) {
                    throw new BusinessException(ErrorCode.CATEGORY_DISABLED);
                }
            }
            var currentSkus = skus.selectByProductForShare(productId);
            if (request.status() == ProductSaleStatusRequest.SaleStatus.ON_SALE
                    && currentSkus.stream().noneMatch(s -> Boolean.TRUE.equals(s.getEnabled()))) {
                throw new BusinessException(ErrorCode.PRODUCT_NOT_READY);
            }
            if (products.updateSaleStatus(productId, request.status().name(), request.expectedVersion()) != 1) {
                throw new BusinessException(ErrorCode.STATE_CONFLICT);
            }
            invalidations.enqueue(productId, ProductCacheInvalidationOutbox.Type.SALE_STATUS);
            var details = currentSkus.stream().map(s -> new SkuCreatedVO(
                    s.getId().toString(), s.getProductId().toString(),
                    s.getSkuCode(), s.getSpecName(), s.getWeightGram(),
                    s.getPriceFen(), s.getEnabled(), null, s.getVersion())).toList();
            return new ProductCreatedVO(
                    product.getId().toString(), product.getCategoryId().toString(), product.getName(),
                    product.getBrand(), product.getGlutenType(), product.getUsageText(),
                    product.getIngredients(), product.getStorage(), product.getShelfLifeDays(),
                    product.getImageUrl(), request.status().name(), request.expectedVersion() + 1, details);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }
}
