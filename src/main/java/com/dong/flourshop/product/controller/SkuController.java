package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.dto.SkuCreateRequest;
import com.dong.flourshop.product.service.SkuService;
import com.dong.flourshop.product.vo.SkuCreatedVO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/admin/skus")
public class SkuController {
    private final SkuService service;

    public SkuController(SkuService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Result<SkuCreatedVO>> create(@Valid @RequestBody SkuCreateRequest request) {
        var sku = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/skus/" + sku.skuId()))
                .body(Result.success(sku));
    }
}
