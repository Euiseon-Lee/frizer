package com.euiseon.friger.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 분류 카탈로그. 화면의 분류 선택기와 같은 서비스(FoodCategoryService)를 쓴다. */
@RestController
@RequestMapping("/api/v1")
public class ApiCategoryController {
    private final ApiViewFactory views;

    public ApiCategoryController(ApiViewFactory views) { this.views = views; }

    @GetMapping("/categories")
    public ApiViews.Catalog categories() {
        return views.catalog();
    }
}
