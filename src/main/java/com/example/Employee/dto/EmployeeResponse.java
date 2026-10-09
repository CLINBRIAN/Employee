package com.example.Employee.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class EmployeeResponse {
    private Long id;
    private String name;
    private String email;
    private String department;
    private double salary;

    public EmployeeResponse() {
    }

    public EmployeeResponse(Long id, String name, String email, String department, double salary) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.department = department;
        this.salary = salary;
    }

    public EmployeeResponse(String name, String email,String department , double salary) {
        this.name = name;
        this.email = email;
        this.department = department;
        this.salary = salary;
    }
}
