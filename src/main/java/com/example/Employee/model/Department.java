package com.example.Employee.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@Entity
@NoArgsConstructor
public class Department {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @NotBlank
    private String name;

    @OneToMany(mappedBy = "department",
            cascade = CascadeType.PERSIST
    )
    private List<Employee> employees = new ArrayList<>();

    //synchronizing, HELPER MTHDS

    /// / Add an employee to this department
    // in case of an employee is added, happens on both sides,
    public void addEmployee(Employee employee) {
        employees.add(employee);
        employee.setDepartment(this);
    }

    /// / Remove an employee from this department
    // in case of an employee is removed, happens on both sides, for orphanremoval
    public void removeEmployee(Employee employee) {
        employees.remove(employee);
        employee.setDepartment(null);
    }

}
