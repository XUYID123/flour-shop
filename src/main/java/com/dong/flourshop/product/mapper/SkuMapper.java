package com.dong.flourshop.product.mapper;

import com.dong.flourshop.common.checkout.ProductQuote;
import com.dong.flourshop.product.entity.SkuEntity;
import com.dong.flourshop.product.vo.CartSkuVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface SkuMapper {
    Integer selectShelfLifeDays(@Param("skuId") long skuId);

    SkuEntity selectVisibleById(@Param("skuId") long skuId);

    List<CartSkuVO> selectCartMetadata(@Param("skuIds") List<Long> skuIds);

    List<ProductQuote.Line> selectQuoteLines(@Param("skuIds") List<Long> skuIds);

    List<SkuEntity> selectEnabledByProduct(@Param("productId") long productId);

    List<SkuEntity> selectByProductForShare(@Param("productId") long productId);

    int insert(SkuEntity sku);
}
