package com.dong.flourshop.product.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.product.dto.CategoryCreateRequest;
import com.dong.flourshop.product.service.CategoryService;
import com.dong.flourshop.product.vo.CategoryListItemVO;
import com.dong.flourshop.product.vo.CategoryVO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CategoryController {
    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    @GetMapping("/categories")
    public Result<List<CategoryListItemVO>> list() {
        return Result.success(service.listEnabled());
    }

    @PostMapping("/admin/categories")
    public ResponseEntity<Result<CategoryVO>> create(@Valid @RequestBody CategoryCreateRequest request) {
        var category = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/categories/" + category.categoryId()))
                .body(Result.success(category));
    }
}
