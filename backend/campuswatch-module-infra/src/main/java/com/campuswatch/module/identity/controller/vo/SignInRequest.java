package com.campuswatch.module.identity.controller.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignInRequest(
        @NotBlank(message = "login 不能为空") @Size(max = 64, message = "login 长度不能超过 64")
                String login,
        @NotBlank(message = "password 不能为空") @Size(max = 128, message = "password 长度不能超过 128")
                String password) {}
