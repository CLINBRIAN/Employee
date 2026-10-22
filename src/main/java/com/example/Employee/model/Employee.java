package com.example.Employee.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Setter
@Getter
@NoArgsConstructor
@Entity
@Table(name = "employee",
        indexes = {               //tells hibernate in our employee table we have additional db index apart from Id. rem
                @Index(name = "idx_employee_salary_department",
                        columnList = "salary,department_id")
        }
)
public class Employee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @NotBlank //represents both null and empty
    private String name;
    @NotBlank
    @Email
    private String email;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;
    @Positive
    private double salary;

    @Column(name="phone_number", length = 30)
    private String phoneNumber;

    //this is for optimistic locking concurrency. you can look for pessimistic locking in the repository
    @Version
    private Long version;


    public Employee(Long id, String name, String email, Department department, double salary) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.department = department;
        this.salary = salary;
    }

    public Employee(String name, String email, Department department, double salary) {
        this.department = department;
        this.email = email;
        this.name = name;
        this.salary = salary;
    }

    public String toString() {
        return id + " " + name + " " + email + " " + department + " " + salary;
    }

}
