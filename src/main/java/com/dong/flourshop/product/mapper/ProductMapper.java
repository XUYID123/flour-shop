package com.dong.flourshop.product.mapper;

import com.dong.flourshop.product.dto.ProductListQuery;
import com.dong.flourshop.product.entity.ProductEntity;
import com.dong.flourshop.product.vo.ProductSummaryVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ProductMapper {
    long countPublicProducts(@Param("query") ProductListQuery query);

    List<ProductSummaryVO> selectPublicProducts(@Param("query") ProductListQuery query, @Param("offset") long offset);

    ProductEntity selectVisibleById(@Param("id") long id);

    ProductEntity selectForUpdate(@Param("id") long id);

    int updateSaleStatus(@Param("id") long id,
                         @Param("status") String status,
                         @Param("expectedVersion") long expectedVersion);

    @Select("SELECT id FROM product_spu WHERE id = #{id} FOR SHARE")
    Long selectIdForShare(@Param("id") long id);

    int insert(ProductEntity product);
}
