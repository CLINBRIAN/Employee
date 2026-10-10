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
    private String phoneNumber;

    public EmployeeResponse() {
    }

    public EmployeeResponse(Long id, String name, String email, String department, double salary, String phoneNumber) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.department = department;
        this.salary = salary;
        this.phoneNumber = phoneNumber;
    }

    public EmployeeResponse(String name, String email,String department , double salary, String phoneNumber) {
        this.name = name;
        this.email = email;
        this.department = department;
        this.salary = salary;
        this.phoneNumber = phoneNumber;
    }
}
