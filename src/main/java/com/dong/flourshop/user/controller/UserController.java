package com.dong.flourshop.user.controller;

import com.dong.flourshop.common.result.Result;
import com.dong.flourshop.user.dto.UserRegisterRequest;
import com.dong.flourshop.user.service.UserService;
import com.dong.flourshop.user.vo.UserVO;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<Result<UserVO>> register(@Valid @RequestBody UserRegisterRequest request) {
        UserVO user = userService.register(request);
        return ResponseEntity.created(URI.create("/api/v1/users/" + user.userId()))
                .body(Result.success(user));
    }
}
