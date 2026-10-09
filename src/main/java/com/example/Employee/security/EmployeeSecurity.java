package com.example.Employee.security;

import com.example.Employee.model.User;
import com.example.Employee.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component("employeeSecurity")
@RequiredArgsConstructor
public class EmployeeSecurity {
    private final UserRepository userRepository;

    public boolean canModify(Authentication authentication, Long employeeId) {
        String username = authentication.getName();
        User user = userRepository.findByUsername(username).orElse(null);

        if (user == null || user.getEmployee() == null) {
            return false;
        }
        return user.getEmployee().getId().equals(employeeId);
    }
}
