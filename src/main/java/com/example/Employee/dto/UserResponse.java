package com.example.Employee.dto;

import com.example.Employee.model.Role;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UserResponse {
    private Long id;
    private String username;
    private Role role;
    private Long employeeId;

    public UserResponse(Long id, String username, Role role, Long employeeId) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.employeeId = employeeId;
    }
}
