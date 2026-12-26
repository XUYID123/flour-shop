package com.dong.flourshop.user.vo;

import java.util.List;

public record UserVO(String userId, String username, List<String> roles) {
}
