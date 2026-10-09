package com.example.Employee.exception;

public class DepartmentHasEmployeesException extends RuntimeException{
    public DepartmentHasEmployeesException(String message){
        super( message);
    }
}
