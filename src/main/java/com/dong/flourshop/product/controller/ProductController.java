package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.dto.ProductCreateRequest;
import com.dong.flourshop.product.dto.ProductSaleStatusRequest;
import com.dong.flourshop.product.service.ProductSaleService;
import com.dong.flourshop.product.service.ProductService;
import com.dong.flourshop.product.vo.ProductCreatedVO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/admin/products")
public class ProductController {
    private final ProductService service;
    private final ProductSaleService sales;

    public ProductController(ProductService service, ProductSaleService sales) {
        this.service = service;
        this.sales = sales;
    }

    @PutMapping("/{productId}/sale-status")
    public Result<ProductCreatedVO> changeSaleStatus(@PathVariable("productId") String productId,
                                                     @Valid @RequestBody ProductSaleStatusRequest request) {
        return Result.success(sales.changeStatus(productId, request));
    }

    @PostMapping
    public ResponseEntity<Result<ProductCreatedVO>> create(@Valid @RequestBody ProductCreateRequest request) {
        var product = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/products/" + product.productId()))
                .body(Result.success(product));
    }
}
