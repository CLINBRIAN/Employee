package com.example.Employee.dto;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter
@Getter
@NoArgsConstructor
public class UserRequest {
    @NotBlank
    private String username;

    @NotBlank
    private String password;

    @NotNull
    private Long employeeId;

    public UserRequest(String username, String password, Long employeeId) {
        this.employeeId = employeeId;
        this.password = password;
        this.username = username;
    }
}
