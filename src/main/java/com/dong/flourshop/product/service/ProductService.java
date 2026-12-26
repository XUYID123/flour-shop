package com.dong.flourshop.product.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.dto.ProductCreateRequest;
import com.dong.flourshop.product.entity.ProductEntity;
import com.dong.flourshop.product.mapper.CategoryMapper;
import com.dong.flourshop.product.mapper.ProductMapper;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ProductService {
    private final ProductMapper products;
    private final CategoryMapper categories;

    public ProductService(ProductMapper products, CategoryMapper categories) {
        this.products = products;
        this.categories = categories;
    }

    @Transactional
    @BizLog(action = "PRODUCT_CREATE", bizId = "#result.productId")
    public ProductCreatedVO create(ProductCreateRequest request) {
        long categoryId;
        try {
            categoryId = Long.parseLong(request.categoryId());
        } catch (NumberFormatException invalid) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR);
        }
        try {
            var category = categories.selectForShare(categoryId);
            if (category == null) {
                throw new BusinessException(ErrorCode.CATEGORY_NOT_FOUND);
            }
            if (!Boolean.TRUE.equals(category.getEnabled())) {
                throw new BusinessException(ErrorCode.CATEGORY_DISABLED);
            }
            var entity = new ProductEntity();
            entity.setCategoryId(categoryId);
            entity.setName(request.name());
            entity.setBrand(request.brand());
            entity.setGlutenType(request.glutenType().name());
            entity.setUsageText(request.usageText());
            entity.setIngredients(request.ingredients());
            entity.setStorage(request.storage());
            entity.setShelfLifeDays(request.shelfLifeDays());
            entity.setImageUrl(request.imageUrl());
            if (products.insert(entity) != 1 || entity.getId() == null) {
                throw new IllegalStateException("Product insert did not return ID");
            }
            return new ProductCreatedVO(
                    entity.getId().toString(), Long.toString(categoryId), entity.getName(),
                    entity.getBrand(), entity.getGlutenType(), entity.getUsageText(), entity.getIngredients(),
                    entity.getStorage(), entity.getShelfLifeDays(), entity.getImageUrl(),
                    "OFF_SHELF", 1, List.of());
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }
}
