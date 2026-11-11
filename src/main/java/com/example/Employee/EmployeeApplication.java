package com.example.Employee;


import com.example.Employee.repository.EmployeeRepository;

import lombok.RequiredArgsConstructor;
import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;


@SpringBootApplication
@RequiredArgsConstructor
@EnableCaching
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
//    @Bean
//    ApplicationRunner inspectCacheConfig(RedisCacheConfiguration config) {
//        return args -> System.out.println(
//                "REDIS CACHE CONFIG: " + config
//        );
//    }
//@Bean
//    ApplicationRunner inspectFlyway(Flyway flyway) {
//        return args -> {
//            System.out.println("\n===== FLYWAY MIGRATION DIAGNOSTIC =====");
//
//            for (var migration : flyway.info().all()) {
//                System.out.println(
//                        migration.getVersion() + " | " +
//                                migration.getDescription() + " | " +
//                                migration.getType() + " | " +
//                                migration.getScript() + " | " +
//                                migration.getState()
//                );
//            }
//
//            System.out.println("===== END DIAGNOSTIC =====\n");
//        };
//    }


}
