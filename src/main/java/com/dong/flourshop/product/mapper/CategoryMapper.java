package com.dong.flourshop.product.mapper;

import com.dong.flourshop.product.entity.CategoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CategoryMapper {
    int insert(CategoryEntity category);

    List<CategoryEntity> selectEnabled();

    CategoryEntity selectForShare(@Param("id") long id);
}
