package com.example.Employee.repository;

import com.example.Employee.model.Role;
import com.example.Employee.model.User;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    //checking whether this account exists
    boolean existsByEmployeeId(Long employeeId);

    boolean existsByRole(Role role);

}
