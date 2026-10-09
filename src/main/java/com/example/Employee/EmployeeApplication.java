package com.example.Employee;

import com.example.Employee.model.Employee;

import com.example.Employee.repository.EmployeeRepository;
import com.example.Employee.service.EmployeeService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@SpringBootApplication
@RequiredArgsConstructor
public class EmployeeApplication {

    public static void main(String[] args) {
        SpringApplication.run(EmployeeApplication.class, args);
    }

    private final EmployeeRepository repository;
    /// /for testing N+1
    private final PasswordEncoder passwordEncoder;
    @Bean
    public CommandLineRunner test() {
        return args -> {
//            List<Employee> employees = repository.findAll();
////
////            for (Employee employee: employees){
////                System.out.println(employee.getName()+"->"+
////                        employee.getDepartment().getName());
////            }

        };

    }

}
