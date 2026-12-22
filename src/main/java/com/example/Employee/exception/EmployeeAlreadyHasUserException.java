package com.example.Employee.exception;

public class EmployeeAlreadyHasUserException extends RuntimeException{
    public EmployeeAlreadyHasUserException(String message)
    {
        super(message);
    }
}
