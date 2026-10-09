package com.example.Employee.controller;
import com.example.Employee.dto.AdminUserRequest;
import com.example.Employee.dto.UserRequest;
import com.example.Employee.dto.UserResponse;
import com.example.Employee.model.User;
import com.example.Employee.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @PostMapping()
    public UserResponse createUser(@Valid @RequestBody UserRequest userRequest){
        return userService.createUser(userRequest);
    }
    @PostMapping("/admin")
    public ResponseEntity<UserResponse> createAdmin(@Valid @RequestBody AdminUserRequest adminUserRequest){
        UserResponse savedUser = userService.createAdmin(adminUserRequest);
        return ResponseEntity.status(201).body(savedUser);
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long userId, Authentication authentication){
         userService.deleteUser(userId, authentication);

        return ResponseEntity.noContent().build();
    }
}
