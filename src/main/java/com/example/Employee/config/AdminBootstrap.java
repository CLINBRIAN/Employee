package com.example.Employee.config;

import com.example.Employee.exception.EmployeeAlreadyHasUserException;
import com.example.Employee.exception.EmployeeNotFoundException;
import com.example.Employee.model.Employee;
import com.example.Employee.model.Role;
import com.example.Employee.model.User;
import com.example.Employee.repository.EmployeeRepository;
import com.example.Employee.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@ConditionalOnProperty(name = "app.bootstrap-admin.enabled",   //this is to make sure that a SUPER-ADMIN is class is not loaded each time, only when required
        havingValue = "true"
)
@Component
@RequiredArgsConstructor
public class AdminBootstrap implements CommandLineRunner {
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${ADMIN_USERNAME}")
    private String adminUsername;
    @Value("${ADMIN_PASSWORD}")
    private String adminPassword;
    @Value("${ADMIN_EMPLOYEE_ID}")
    private Long adminEmployeeId;

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        // 1. Don't create another ADMIN if one already exists
        if (userRepository.existsByRole(Role.SUPER_ADMIN)) {
            return;
        }
        // 2. Make sure the configured username isn't already taken
        if (userRepository.findByUsername(adminUsername).isPresent()) {
            throw new IllegalArgumentException("Cannot create ADMIN: username already exists");
        }
        // 3. Find the Employee that will own the ADMIN account
        Employee employee = employeeRepository.findById(adminEmployeeId).orElseThrow(() ->
                new EmployeeNotFoundException("Bootstrap ADMIN employee not found: " + adminEmployeeId));

        // 4. Make sure that Employee doesn't already have a User account
        if (userRepository.existsByEmployeeId(adminEmployeeId)) {
            throw new IllegalArgumentException("Bootstrap ADMIN employee already has a user account");
        }

        User user = new User();
        user.setUsername(adminUsername);
        user.setPassword(passwordEncoder.encode(adminPassword));   // Never store the environment-variable password directly
        user.setRole(Role.SUPER_ADMIN);
        user.setEmployee(employee);

        userRepository.save(user);
        System.out.println("Initial ADMIN account created successfully.");
    }

}
