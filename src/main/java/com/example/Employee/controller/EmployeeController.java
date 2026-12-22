package com.example.Employee.controller;

import com.example.Employee.dto.*;

import com.example.Employee.model.Employee;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.example.Employee.service.EmployeeService;

import java.util.List;


@Slf4j
@RestController  //tells Spring this class handles HTTP requests
@RequestMapping("/employees")    //this is the baseURL
@AllArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;

    @PostMapping
    public ResponseEntity<EmployeeResponse> addEmployee(@Valid @RequestBody EmployeeRequest employeeRequest){
        EmployeeResponse savedEmployee = employeeService.addEmployee(employeeRequest);
        return ResponseEntity.status(201).body(savedEmployee);
    }

    //@PathVariable
    //→ value is part of the URL path
    @GetMapping("/{id}")
    public ResponseEntity<EmployeeResponse> getEmployeeById(@PathVariable Long id){
        EmployeeResponse foundEmployee = employeeService.getEmployeeById(id);
        return ResponseEntity.ok(foundEmployee);
    }

    @GetMapping
    public List<EmployeeResponse> getAllEmployees(){
        return employeeService.getAllEmployees();
    }

    @PutMapping("/{id}")
    public EmployeeResponse updateEmployee(@Valid @RequestBody EmployeeRequest updatedEmployee,
                                           @PathVariable Long id){
        return employeeService.updateEmployee(updatedEmployee,id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<EmployeeResponse> deleteEmployeeById(@PathVariable Long id){
        EmployeeResponse deletedEmployee = employeeService.deleteEmployee(id);
        return ResponseEntity.ok(deletedEmployee);
    }
    @PatchMapping("/{id}")
    public ResponseEntity<EmployeeResponse> patchEmployee(@Valid @RequestBody EmployeePatchRequest patchRequest, @PathVariable Long id){
        EmployeeResponse employee = employeeService.patchEmployee(patchRequest, id);
        return ResponseEntity.ok(employee);
    }

    @GetMapping("/me")
    public ResponseEntity<EmployeeResponse> getMyProfile(Authentication authentication){
        EmployeeResponse employee =
                employeeService.getMyProfile(authentication);
        return ResponseEntity.ok(employee);
    }

    @PatchMapping("/me")
    public ResponseEntity<EmployeeResponse> patchMyProfile(
            @Valid @RequestBody EmployeeProfileUpdateRequest request, Authentication authentication){
        EmployeeResponse updateEmployee =
                employeeService.patchMyProfile(request, authentication);
        return ResponseEntity.ok(updateEmployee);
    }

    @GetMapping("/salary/{salary}")
    public List<EmployeeResponse> getEmployeesBySalary(@PathVariable double salary){
       return employeeService.getEmployeesBySalary(salary);

    }

    @GetMapping("/department/{department}/salary/{salary}")
    public List<EmployeeResponse> getEmployeesByDepartmentAndSalary(@PathVariable String department, @PathVariable double salary){
        return employeeService.getEmployeesByDepartmentAndSalary(department, salary);
    }

    //@RequestParam
    //→ value is a query parameter
    @GetMapping("/search")
    public List<EmployeeResponse> getEmployeesBySalaryAndDepartments(@RequestParam double salary, @RequestParam List<String> departments){
        return employeeService.getEmployeesBySalaryAndDepartments(salary, departments);
    }

    @GetMapping("/ordered")
    public List<EmployeeResponse> getEmployeesOrderedByName(){
        return employeeService.getEmployeesOrderedByName();
    }

    @GetMapping("/pagination")
    public Page<EmployeeResponse> getAllReEmployees(Pageable pageable){
        return employeeService.getAllEmployees(pageable);

    }
    @GetMapping("/department/{department}/pagination")
    public Page<EmployeeResponse> findEmployeeByDepartment(@PathVariable String department, Pageable pageable){
        return employeeService.findEmployeeByDepartment(department, pageable);
    }

    //optional filters in such a way that, can run either of
    ///search?department=technology
    ///search?minSalary=300000
    ///search?department=technology&minSalary=300000
    @GetMapping("/pagination/search")
    public Page<EmployeeResponse> searchEmployee(@RequestParam(required = false) String department,
                                                 @RequestParam(required = false) Double minSalary,
                                                 Pageable pageable){
        return employeeService.searchEmployee(department, minSalary, pageable);
    }

    @PutMapping("/lock/{id}")
    public ResponseEntity<EmployeeResponse> updateEmployeeByLock(@Valid @RequestBody EmployeeRequest request,
                                                                 @PathVariable Long id){
        EmployeeResponse employeeResponse = employeeService.updateEmployeeByLock(request,id);
        return ResponseEntity.ok(employeeResponse);
    }

    @GetMapping("/summaries")
    public List<EmployeeSummary> getEmployeeSummaries() {
        return employeeService.getEmployeeSummaries();
    }

//    @GetMapping("/test-long-transaction/{id}")
//    public void testLongTransaction(@PathVariable Long id) {
//        employeeService.simulateLongRunningTransaction(id);
//    }
}
