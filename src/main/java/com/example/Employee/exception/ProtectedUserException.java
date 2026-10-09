package com.example.Employee.exception;

public class ProtectedUserException extends RuntimeException{
    public ProtectedUserException(String message){
        super(message);
    }
}
