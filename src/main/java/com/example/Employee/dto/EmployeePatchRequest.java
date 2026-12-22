package com.example.Employee.dto;


import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

//this class is for PATCH request
@Setter
@Getter
public class EmployeePatchRequest {
    private String name;
    @Email
    private String email;
    @Positive
    private Long departmentId;
    @Positive
    private Double salary;

    private String phoneNumber;

    //double salary by default returns 0.0 but Doubles returns null

    public EmployeePatchRequest() {
    }

}
