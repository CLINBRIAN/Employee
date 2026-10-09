package com.example.Employee.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AdminUserRequest {
    @NotBlank
    private String username;
    @NotBlank
    private String password;
    @NotNull
    private Long employeeId;
}
