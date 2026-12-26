package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.auth.AuthIdentity;
import com.dong.flourshop.common.auth.CustomerTierProvider;
import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.service.ProductQueryService;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import com.dong.flourshop.product.vo.ProductPageVO;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
public class PublicProductController {
    private final ProductQueryService service;
    private final CustomerTierProvider tierProvider;

    public PublicProductController(ProductQueryService service, ObjectProvider<CustomerTierProvider> tierProvider) {
        this.service = service;
        this.tierProvider = tierProvider == null ? null : tierProvider.getIfAvailable();
    }

    @GetMapping
    public Result<ProductPageVO> list(HttpServletRequest request,
                                      @RequestParam(name = "categoryId", required = false) String categoryId,
                                      @RequestParam(name = "keyword", required = false) String keyword,
                                      @RequestParam(name = "sort", required = false) String sort,
                                      @RequestParam(name = "page", required = false) String page,
                                      @RequestParam(name = "size", required = false) String size) {
        var identity = AuthIdentity.current(request);
        String tier = identity.map(this::resolveTier).orElse(null);
        return Result.success(service.list(categoryId, keyword, sort, page, size, identity.isPresent(), tier));
    }

    @GetMapping("/{productId}")
    public Result<ProductCreatedVO> detail(HttpServletRequest request,
                                           @PathVariable("productId") String productId) {
        var identity = AuthIdentity.current(request);
        String tier = identity.map(this::resolveTier).orElse(null);
        return Result.success(service.detail(productId, identity.isPresent(), tier));
    }

    private String resolveTier(AuthIdentity identity) {
        return tierProvider == null
                ? CustomerTierProvider.RETAIL
                : CustomerTierProvider.normalize(tierProvider.resolveTier(identity.userId()));
    }
}
