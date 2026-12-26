package com.dong.flourshop.product.service;

import com.dong.flourshop.common.exception.BusinessException;
import com.dong.flourshop.common.exception.ErrorCode;
import com.dong.flourshop.common.logging.BizLog;
import com.dong.flourshop.product.dto.CategoryCreateRequest;
import com.dong.flourshop.product.entity.CategoryEntity;
import com.dong.flourshop.product.mapper.CategoryMapper;
import com.dong.flourshop.product.vo.CategoryListItemVO;
import com.dong.flourshop.product.vo.CategoryVO;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CategoryService {
    private final CategoryMapper mapper;

    public CategoryService(CategoryMapper mapper) {
        this.mapper = mapper;
    }

    public List<CategoryListItemVO> listEnabled() {
        try {
            return mapper.selectEnabled().stream()
                    .map(c -> new CategoryListItemVO(c.getId().toString(), c.getName(), c.getSort()))
                    .toList();
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
    }

    @BizLog(action = "CATEGORY_CREATE", bizId = "#result.categoryId")
    public CategoryVO create(CategoryCreateRequest request) {
        var entity = new CategoryEntity();
        entity.setName(request.getName());
        entity.setSort(request.getSort());
        entity.setEnabled(request.getEnabled());
        try {
            if (mapper.insert(entity) != 1 || entity.getId() == null) {
                throw new IllegalStateException("Category insert did not return a generated ID");
            }
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(ErrorCode.CATEGORY_NAME_EXISTS);
        } catch (TransientDataAccessException | DataAccessResourceFailureException
                 | RecoverableDataAccessException unavailable) {
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE, unavailable);
        }
        return new CategoryVO(entity.getId().toString(), entity.getName(), entity.getSort(), entity.getEnabled());
    }
}
