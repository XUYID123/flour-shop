package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.service.SkuService;
import com.dong.flourshop.product.vo.SkuCreatedVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/skus")
public class PublicSkuController {
    private final SkuService service;

    public PublicSkuController(SkuService service) {
        this.service = service;
    }

    @GetMapping("/{skuId}")
    public Result<SkuCreatedVO> detail(@PathVariable("skuId") String skuId) {
        return Result.success(service.detail(skuId));
    }
}
