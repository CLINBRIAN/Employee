package com.example.Employee.repository;

import com.example.Employee.dto.EmployeeSummary;
import com.example.Employee.model.Employee;
import jakarta.persistence.Entity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Optional;

@Repository
public interface EmployeeRepository extends JpaRepository<Employee, Long> {
    public List<Employee> findBySalaryLessThanEqual(double salary);

    //    @Query("SELECT e FROM Employee e WHERE e.salary> :salary")
//    List<Employee> findEmployeesWithSalaryGreaterThan(@Param("salary") double salary);

    List<Employee> findByDepartment_NameAndSalaryGreaterThan(String department, double salary);

    List<Employee> findBySalaryGreaterThanAndDepartment_NameIn(double salary,
                                                          List<String> departments);

    //sorting in JPA query
    List<Employee> findAllByOrderByNameDesc();

    //Pagination
    Page<Employee> findAll(Pageable pageable);

    //Give me technology employees, 5 at a time, sorted by salary from highest to lowest.
    Page<Employee> findByDepartment_Name(String department, Pageable pageable);

    //dynamic filtering
    @Query("""
            SELECT e FROM Employee e
            WHERE (:department IS NULL OR e.department.name= :department)
            AND (:minSalary IS NULL OR e.salary>= :minSalary)
            """
    )
    Page<Employee> searchEmployee(@Param("department") String department,
                                  @Param("minSalary") Double minSalary,
                                  Pageable pageable);

    //for pessimistic locking. you can look for optimistic concurrency in the entity
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(" SELECT e FROM Employee e WHERE e.id= :id")
    Optional<Employee> findEmployeeForUpdate(@Param("id") Long id);

    //N+1 problem sltn, join fetch used for testing
    @   Query("""
            SELECT e FROM Employee e
            JOIN FETCH e.department
            """)
     List<Employee> findAllWithDepartment();

    //N+1, a better solution for the above method. no using query
    @EntityGraph(attributePaths = "department")
    @Override
    List<Employee> findAll();

    //DTO prejections, The repository query creates the DTO directly here.
    @Query("""
     SELECT new com.example.Employee.dto.EmployeeSummary(e.id, e.name, e.department.name)
     FROM Employee e
     """)
    List<EmployeeSummary> findEmployeeSummaries();


//    @Query("SeLECT e FROM Employee e WHERE e.salary> :salary AND e.department= :department ")
//    List<Employee> FindEmployeeWithSalaryGreaterThanAndDepartment(@Param("salary")double salary, @Param("department") String department);

//    @Query("""
//            SELECT e FROM Employee e
//            WHERE e.salary> :salary AND
//                  e.department IN= :departments AND
//                LOWER(e.email) LIKE LOWER(CONCAT('%',:email, '%'))
//            """)
//
//   List<Employee> findEmployeeBySalaryGreaterThanAndDepartmentInAndEmailContaining(@Param("salary") double salary,
//                                                                       @Param("department") List<String> departments,
//                                                                       @Param("email") String email);
//

    /// /    1. have a salary >= the supplied salary
    /// /2. have a name containing the supplied text
    /// /3. belong to either the supplied department OR a second supplied department
//
//    @Query("""
//            SELECT e FROM Employee e
//            WHERE e.salary>= :salary AND
//                LOWER(e.name) like LOWER(CONCAT('%', :name, '%')) AND
//                e.department.name IN :departments
//            """)
//    List<Employee> findEmployeeWithSalaryGreaterThanNameContainingDepartmentIN(@Param("salary") double salary,
//                                                                               @Param("name") String name,
//                                                                               @Param("department") List<String> departments);
//
//    @Query("""
//             SELECT e FROM Employee e
//             ORDER BY e.salary DESC
//            """)
//    List<Employee> findEmployeeWithSalaryDesc(@Param("salary") double salary);

}

