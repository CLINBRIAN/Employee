package com.example.Employee.service;

import com.example.Employee.dto.AdminUserRequest;
import com.example.Employee.dto.UserRequest;
import com.example.Employee.dto.UserResponse;
import com.example.Employee.exception.EmployeeAlreadyHasUserException;
import com.example.Employee.exception.EmployeeNotFoundException;
import com.example.Employee.exception.ProtectedUserException;
import com.example.Employee.exception.UserAlreadyExistsException;
import com.example.Employee.model.Employee;
import com.example.Employee.model.Role;
import com.example.Employee.model.User;
import com.example.Employee.repository.EmployeeRepository;
import com.example.Employee.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.AccessDeniedException;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmployeeRepository employeeRepository;

    public User findUserById(Long id) {
        return userRepository.findById(id).orElseThrow(()
                -> new RuntimeException("user not found"));
    }

    public User findUserByUsername(String username) {
        return userRepository.findByUsername(username).orElseThrow(() ->
                new RuntimeException("user not found"));
    }

    @Transactional
    public UserResponse createUser(UserRequest userRequest) {
        Employee employee = employeeRepository.findById(userRequest.getEmployeeId()).orElseThrow(() ->
                new EmployeeNotFoundException("employee not found"));

        if (userRepository.findByUsername(userRequest.getUsername()).isPresent()) {
            throw new UserAlreadyExistsException("username already exists");
        }
        //Does employee already have an account?
        if (userRepository.existsByEmployeeId(userRequest.getEmployeeId())) {
            throw new EmployeeAlreadyHasUserException("employee already has a user account");
        }

        String password = passwordEncoder.encode(userRequest.getPassword());

        User user = new User();
        user.setUsername(userRequest.getUsername());
        user.setPassword(password);
        user.setRole(Role.USER);
        user.setEmployee(employee);

        userRepository.save(user);

        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getEmployee().getId()
        );
    }

    @Transactional
    public UserResponse createAdmin(AdminUserRequest adminUserRequest) {
        Employee employee = employeeRepository.findById(adminUserRequest.getEmployeeId()).orElseThrow(() ->
                new EmployeeNotFoundException("employee not found"));
        if (userRepository.findByUsername(adminUserRequest.getUsername()).isPresent()) {
            throw new UserAlreadyExistsException("user already exists");
        }
        if (userRepository.existsByEmployeeId(adminUserRequest.getEmployeeId())) {
            throw new EmployeeAlreadyHasUserException("employee already has a user account");
        }
        String password = passwordEncoder.encode(adminUserRequest.getPassword());

        User user = new User();
        user.setUsername(adminUserRequest.getUsername());
        user.setPassword(password);
        user.setRole(Role.ADMIN);
        user.setEmployee(employee);

        userRepository.save(user);

        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getEmployee().getId()
        );


    }

    @Transactional
    public void deleteUser(Long userId, Authentication authentication) {
        User targetUser = userRepository.findById(userId).orElseThrow(() ->
                new RuntimeException("user not found"));
//to check if the user is authenticated and authorized
        boolean isSuperAdmin = authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                        Objects.equals(authority.getAuthority(), "ROLE_SUPER_ADMIN"));
        boolean isAdmin = authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMIN"));
        //only ADMIN and SUPER_ADMIN can delete users
        if (!isAdmin && !isSuperAdmin) {
            throw new ProtectedUserException("You are not allowed to delete users");
        }

        //SUPER_ADMIN can never be deleted
        if (targetUser.getRole() == Role.SUPER_ADMIN) {
            throw new ProtectedUserException("SUPER_ADMIN cannot be deleted");
        }
        //ADMIN can only delete user accounts
        if (isAdmin && targetUser.getRole() != Role.USER) {
            throw new ProtectedUserException("ADMIN can only delete USER accounts");
        }
        userRepository.delete(targetUser);


    }
}

