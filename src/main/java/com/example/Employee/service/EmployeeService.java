package com.example.Employee.service;

import com.example.Employee.dto.*;

import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.exception.EmployeeNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.model.User;
import com.example.Employee.repository.DepartmentRepository;
import com.example.Employee.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import com.example.Employee.model.Employee;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import com.example.Employee.repository.EmployeeRepository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;


@Service
@RequiredArgsConstructor        //for the constructor initialization
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final AuditLogService auditLogService;
    private final UserRepository userRepository;

    //    public Employee addEmployee(Employee employee) {    //this was before DTO
//        return employeeRepository.save(employee);
//    }
    //after DTO
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional
    public EmployeeResponse addEmployee(EmployeeRequest employeeRequest) {
        Department department = departmentRepository.findById(employeeRequest.getDepartmentId()).orElseThrow(() ->
                new DepartmentNotFoundException("Department not found"));

        Employee employee = new Employee(
                employeeRequest.getName(),
                employeeRequest.getEmail(),
                department,
                employeeRequest.getSalary());
        employee.setPhoneNumber(employeeRequest.getPhoneNumber());

        employeeRepository.save(employee);

//this is now to call the audit Log
        auditLogService.logAction("CREATE", "Employee", employee.getId());

        return toResponse(employee);

    }


    @Transactional(readOnly = true)  //no modification needed
    public Employee findEmployeeById(Long id) {                                //Entity retrieval
        //with Optional as a return type,
//          Optional<Employee> foundEmployee = employeeRepository.findById(id);
//            if (foundEmployee.isPresent()){
//               return foundEmployee;
//        }
//           throw new EmployeeNotFoundException("Employee id "+id+" not found");
        /// or
        return employeeRepository.findById(id)
                .orElseThrow(() ->
                        new EmployeeNotFoundException("Employee " + id + " not found"));

    }

    //USING DTO

    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional(readOnly = true)
    public EmployeeResponse getEmployeeById(Long id) {                     //API representation
        Employee employee = findEmployeeById(id);

        return toResponse(employee);

    }

    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public List<EmployeeResponse> getAllEmployees() {
        List<Employee> employees = employeeRepository.findAll();

        return employees.stream()
                .map(this::toResponse)
                .toList();
    }

    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EmployeeResponse updateEmployee(EmployeeRequest updatedEmployee, Long id) {
        //code before when using Optional<Employee> as return type
//        Optional<Employee> existingEmployee = findEmployeeById(id);
//        if (existingEmployee.isPresent())
//        Employee employee = existingEmployee.get();
//                       ...
//        return employeeRepository.save(employee);}
        Department department = departmentRepository.findById(updatedEmployee.getDepartmentId()).orElseThrow(() ->
                new DepartmentNotFoundException("Department not found"));

        Employee employee = findEmployeeById(id);

        System.out.println("Before update: " + employee.getVersion());
        //EmployeeRequest  →  Employee
        employee.setName(updatedEmployee.getName());
        employee.setDepartment(department);
        employee.setEmail(updatedEmployee.getEmail());
        employee.setSalary(updatedEmployee.getSalary());
        employee.setPhoneNumber(updatedEmployee.getPhoneNumber());
        //employeeRepository.save(employee);   //no need bcos of dirty checking
        System.out.println("After update: " + employee.getVersion());
//this is now to call the audit Log
        auditLogService.logAction("UPDATE", "Employee", employee.getId());

        return toResponse(employee);

    }

    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional
    public EmployeeResponse deleteEmployee(Long id) {
        //when using Optional 1st mthd
//        Optional<Employee> employeeToDelete = employeeRepository.findById(id);
//        if (employeeToDelete.isPresent()){
//            employeeRepository.deleteById(id);
//            return employeeToDelete.get();
//        }
//        throw new EmployeeNotFoundException("Employee "+id+" not found");
        /// later
        Employee employeeToDelete = findEmployeeById(id);
        employeeRepository.deleteById(id);

        auditLogService.logAction("DELETE","Employee", employeeToDelete.getId());

        return toResponse(employeeToDelete);
    }

    //PATCH /employees/2     ↓
//EmployeePatchRequest     ↓
//find existing Employee     ↓
//Check each field     ↓
//Only non-null fields change     ↓
//save()     ↓
//database updated
    @PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
    @Transactional
    public EmployeeResponse patchEmployee(EmployeePatchRequest patchRequest, Long id) {

        Employee employee = findEmployeeById(id);
        //validation for blank strings
        if (patchRequest.getName() != null && patchRequest.getName().isBlank()){
            throw new IllegalArgumentException("Name cannot be blank");
        }
        if (patchRequest.getPhoneNumber() != null && patchRequest.getPhoneNumber().isBlank()){
            throw new IllegalArgumentException("phone number cannot be blank");
        }

        if (patchRequest.getName() != null) {
            employee.setName(patchRequest.getName());
        }
        if (patchRequest.getEmail() != null) {
            employee.setEmail(patchRequest.getEmail());
        }
        if (patchRequest.getDepartmentId() != null) {
            Department department = departmentRepository.findById(patchRequest.getDepartmentId()).orElseThrow(() ->
                    new DepartmentNotFoundException("Department not found"));

            employee.setDepartment(department);
        }
        if (patchRequest.getSalary() != null) {
            employee.setSalary(patchRequest.getSalary());
        }
        if (patchRequest.getPhoneNumber() != null) {
            employee.setPhoneNumber(patchRequest.getPhoneNumber());
        }
        //employeeRepository.save(employee);

        auditLogService.logAction("UPDATE", "Employee", employee.getId());

        return toResponse(employee);
    }

    //user can now patch the required fields
    @PreAuthorize("hasRole('USER')")
    @Transactional
    public EmployeeResponse patchMyProfile(EmployeeProfileUpdateRequest request, Authentication authentication){
        User user  = userRepository.findByUsername(authentication.getName())
                .orElseThrow(()-> new UsernameNotFoundException("User not found"));

        Employee employee = user.getEmployee();
        //validate for blank string fields
        if (request.getName() != null && request.getName().isBlank()){
            throw new IllegalArgumentException("Name cannot be blank");
        }
        if (request.getPhoneNumber() != null && request.getPhoneNumber().isBlank()){
            throw new IllegalArgumentException("phone number cannot be blank");
        }

        if (request.getName() != null){
            employee.setName(request.getName());
        }
        if (request.getEmail() != null){
            employee.setEmail(request.getEmail());
        }
        if (request.getPhoneNumber() != null){
            employee.setPhoneNumber(request.getPhoneNumber());
        }

        auditLogService.logAction("UPDATE", "Employee", employee.getId());

        return toResponse(employee);

    }
    @PreAuthorize("hasRole('USER')")
    @Transactional(readOnly = true)
    public EmployeeResponse getMyProfile(Authentication authentication){
        User user  = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        Employee employee = user.getEmployee();

        return toResponse(employee);
    }

    public List<EmployeeResponse> getEmployeesBySalary(double salary) {
        List<Employee> employees = employeeRepository.findBySalaryLessThanEqual(salary);

        return employees.stream()
                .map(this::toResponse)
                .toList();
    }

    public List<EmployeeResponse> getEmployeesByDepartmentAndSalary(String department, double salary) {
        List<Employee> employees = employeeRepository.findByDepartment_NameAndSalaryGreaterThan(department, salary);

        return employees.stream()
                .map(this::toResponse).toList();
    }

    public List<EmployeeResponse> getEmployeesBySalaryAndDepartments(double salary,
                                                                     List<String> departments) {
        List<Employee> employees = employeeRepository.findBySalaryGreaterThanAndDepartment_NameIn(salary, departments);

        return employees.stream()
                .map(this::toResponse).toList();
    }

    public List<EmployeeResponse> getEmployeesOrderedByName() {
        List<Employee> employees = employeeRepository.findAllByOrderByNameDesc();

        return employees.stream()
                .map(this::toResponse)
                .toList();
    }

    public Page<EmployeeResponse> getAllEmployees(Pageable pageable) {
        pageable = PageRequest.of(0, 10);
        Page<Employee> employees = employeeRepository.findAll(pageable);

        return employees
                .map(this::toResponse);

    }

    public Page<EmployeeResponse> findEmployeeByDepartment(String department, Pageable pageable) {
        Page<Employee> employees = employeeRepository.findByDepartment_Name(department, pageable);

        return employees.map(this::toResponse);
    }

    public Page<EmployeeResponse> searchEmployee(String department, Double minSalary, Pageable pageable) {
        Page<Employee> employees = employeeRepository.searchEmployee(department, minSalary, pageable);

        return employees.map(this::toResponse);
    }

    //this method when using update using pessimistic locking
    @Transactional
    public EmployeeResponse updateEmployeeByLock(EmployeeRequest updatedEmployee, Long id) {
        Employee employee = employeeRepository.findEmployeeForUpdate(id).orElseThrow(() ->
                new EmployeeNotFoundException("Employee not found"));
        Department department = departmentRepository.findById(updatedEmployee.getDepartmentId()).orElseThrow(() ->
                new DepartmentNotFoundException("department not found"));

        System.out.println("Before update: " + employee.getVersion());

        employee.setName(updatedEmployee.getName());
        employee.setEmail(updatedEmployee.getEmail());
        employee.setDepartment(department);
        employee.setSalary(updatedEmployee.getSalary());

        System.out.println("After update: " + employee.getVersion());
//        try {
//            Thread.sleep(3000);
//        } catch (InterruptedException e) {
//            Thread.currentThread().interrupt();
//        }

        return toResponse(employee);

    }

    //for testing optimistic conflicts
    @Transactional
    public void testOptimisticLock(Long id, double newSalary, long delay) {
        Employee employee = findEmployeeById(id);

        System.out.println(Thread.currentThread().getName() + "version: " + employee.getVersion());
        employee.setSalary(newSalary);
        System.out.println(employee.getSalary());

        // Give the other transaction time to commit

        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        System.out.println(Thread.currentThread().getName() + "Trying to commit...");
    }


    public List<EmployeeSummary> getEmployeeSummaries() {
        return employeeRepository.findEmployeeSummaries();
    }


    //private HELPER, is a useful refactoring because your service has many repeated mappings.
    private EmployeeResponse toResponse(Employee employee) {
        var response = new EmployeeResponse();
        response.setId(employee.getId());
        response.setName(employee.getName());
        response.setEmail(employee.getEmail());
        response.setDepartment(employee.getDepartment().getName());
        response.setSalary(employee.getSalary());
        response.setPhoneNumber(employee.getPhoneNumber());

        return response;
    }

//    @PreAuthorize("hasRole('SUPER_ADMIN')")
//    @Transactional(readOnly = true)
//    public void simulateLongRunningTransaction(Long id) {
//        Employee employee = findEmployeeById(id);
//
//        System.out.println(
//                "Transaction started for employee: " + employee.getId()
//        );
//
//        try {
//            Thread.sleep(20000);
//        } catch (InterruptedException e) {
//            Thread.currentThread().interrupt();
//            throw new RuntimeException("Transaction interrupted", e);
//        }
//
//        System.out.println("Transaction finishing...");
//    }
}
