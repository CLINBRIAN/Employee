package com.example.Employee;

import com.example.Employee.dto.EmployeeRequest;
import com.example.Employee.dto.EmployeeResponse;
import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.exception.EmployeeNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.model.Employee;
import com.example.Employee.repository.DepartmentRepository;
import com.example.Employee.repository.EmployeeRepository;
import com.example.Employee.service.AuditLogService;
import com.example.Employee.service.EmployeeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class) //tells JUnit to initialize Mockito for our test
public class EmployeeServiceTest {
    @Mock
    private EmployeeRepository employeeRepository;
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private AuditLogService auditLogService;
    @InjectMocks
    private EmployeeService employeeService;
    @Captor
    private ArgumentCaptor<Employee> employeeCapture;
    @Captor
    private ArgumentCaptor<Long> idArgumentCaptor = ArgumentCaptor.forClass(Long.class);

    @Test
    void shouldGetEmployeeById() {

        //arrange
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("Kamau");
        employee.setEmail("kama@gmail.com");
        employee.setSalary(100000);


        Department department = new Department();
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));


        //Now we need to execute the actual service method.
        EmployeeResponse response = employeeService.getEmployeeById(1L);

        //assert
        assertEquals(1L, response.getId());
        assertEquals("Kamau", response.getName());
        assertEquals("IT", response.getDepartment());
        assertEquals(100000, response.getSalary());

        // VERIFY: Check repository interaction
        verify(employeeRepository).findById(1L);

    }

    @Test
    void shouldThrowExceptionWhenEmployeeDoesNotExist() {

        when(employeeRepository.findById(5L))
                .thenReturn(Optional.empty());

        assertThrows(EmployeeNotFoundException.class,
                () -> employeeService.getEmployeeById(5L));
    }

    @Test
    void shouldCaptureEmployeeBeforeSaving() {
        //arrange
        Department department = new Department();
        department.setName("IT");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setDepartmentId(1L);
        request.setSalary(100000.0);
        request.setPhoneNumber("07111555555");

        when(departmentRepository.findById(1L))
                .thenReturn(Optional.of(department));

        //act
        employeeService.addEmployee(request);

        //assert
        verify(employeeRepository).save(employeeCapture.capture());

        Employee savedEmployee = employeeCapture.getValue();

        assertEquals("Kamau", savedEmployee.getName());
        assertEquals("kamau@mail.com", savedEmployee.getEmail());

    }

    @Test
    void shouldFindDepartmentBeforeSavingEmployee() {
        //arrange
        Department department = new Department();
        department.setName("IT");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setDepartmentId(1L);
        request.setSalary(100000.0);
        request.setPhoneNumber("07111555555");

        when(departmentRepository.findById(1L))
                .thenReturn(Optional.of(department));

        //act
        employeeService.addEmployee(request);

        //assert
        InOrder inOrder = inOrder(departmentRepository, employeeRepository);

        inOrder.verify(departmentRepository).findById(1L);
        inOrder.verify(employeeRepository).save(any(Employee.class));
    }

    //A user tries to create an employee with departmentId = 99, but department 99 doesn't exist.
    @Test
    void shouldThrowExceptionWhenDepartmentDoesNotExist() {
        // ARRANGE
        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@gmail.com");
        request.setDepartmentId(99L);
        request.setSalary(50000.0);
        request.setPhoneNumber("0712345678");

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        //act and assert
        assertThrows(DepartmentNotFoundException.class,
                () -> employeeService.addEmployee(request));

        //verify
        verify(employeeRepository, never()).save(any(Employee.class));

    }

    // Suppose departmentRepository.findById(99L) throws a RuntimeException because the database is unavailable.

    @Test
    void shouldNotSaveEmployeeWhenDepartmentLookupFails() {
        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@gmail.com");
        request.setDepartmentId(99L);
        request.setSalary(50000.0);
        request.setPhoneNumber("0712345678");

        when(departmentRepository.findById(99L))
                .thenThrow(new RuntimeException(("Database currently unavailable")));

        assertThrows(RuntimeException.class,
                () -> employeeService.addEmployee(request));

        verify(employeeRepository, never()).save(any(Employee.class));
    }

    //update
    @Test
    void shouldUpdateEmployeeSuccessfully() {
        //ARRANGE
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("JOhn");
        employee.setEmail("john@mail.com");
        employee.setSalary(70000);

        Department oldDepartment = new Department();
        oldDepartment.setName("HR");
        employee.setDepartment(oldDepartment);

        Department newDepartment = new Department();
        newDepartment.setName("iT");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setSalary(100000.0);
        request.setDepartmentId(2L);
        request.setPhoneNumber("0711666666");

        when(departmentRepository.findById(2L))
                .thenReturn(Optional.of(newDepartment));
        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        oldDepartment.setId(1L);
        newDepartment.setId(2L);

        //ACT
        EmployeeResponse response = employeeService.updateEmployee(request, 1L);

        //ASSERT
        assertEquals("Kamau", response.getName());
        assertEquals("iT", response.getDepartment());
        assertEquals(100000.0, response.getSalary());

        //VERIFY
        verify(auditLogService).logAction("UPDATE", "Employee", 1L);
        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldThrowExceptionWhenUpdatingNonExistentEmployee() {
        //ARRANGE
        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setDepartmentId(2L);

        Department department = new Department();
        department.setId(2L);
        department.setName("IT");

        //you have to look up both from database the actual implementation acts so:
        when(departmentRepository.findById(2L))
                .thenReturn(Optional.of(department));
        when(employeeRepository.findById(99L))
                .thenReturn(Optional.empty());

        //ACT AND ASSERT
        assertThrows(EmployeeNotFoundException.class, () ->
                employeeService.updateEmployee(request, 99L));

        //VERIFY
        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldThrowExceptionWhenUpdatingToNonExistentDepartment() {
        //ARRANGE
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("John");

        Department oldDepartment = new Department();
        oldDepartment.setId(1L);
        oldDepartment.setName("HR");

        employee.setDepartment(oldDepartment);

        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setDepartmentId(99L);

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        //ACT
        assertThrows(DepartmentNotFoundException.class, () ->
                employeeService.updateEmployee(request, request.getDepartmentId()));

        //VERIFY
        verify(employeeRepository, never()).findById(1L);
        verifyNoInteractions(employeeRepository);

    }

    @Test
    void shouldThrowExceptionWhenUpdatingAndAuditlogFails() {
        //ARRANGE
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("JOhn");
        employee.setEmail("john@mail.com");
        employee.setSalary(70000);

        Department oldDepartment = new Department();
        oldDepartment.setId(1L);
        oldDepartment.setName("HR");

        employee.setDepartment(oldDepartment);

        Department newDepartment = new Department();
        newDepartment.setId(2L);
        newDepartment.setName("iT");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setSalary(100000.0);
        request.setDepartmentId(2L);
        request.setPhoneNumber("0711666666");

        when(departmentRepository.findById(2L))
                .thenReturn(Optional.of(newDepartment));
        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        //act
        doThrow(new RuntimeException("Audit logging failed"))
                .when(auditLogService)
                .logAction("UPDATE", "Employee", 1L);

        //assert
        assertThrows(RuntimeException.class, () ->
                employeeService.updateEmployee(request, 1L));
        assertEquals("Kamau", employee.getName());


        //verify
        InOrder inOrder = inOrder(departmentRepository, employeeRepository, auditLogService);

        inOrder.verify(departmentRepository).findById(2L);
        inOrder.verify(employeeRepository).findById(1L);
        inOrder.verify(auditLogService)
                .logAction("UPDATE", "Employee", 1L);

        verify(employeeRepository, never()).save(any(Employee.class));
    }

    //delete
    @Test
    void shouldDeleteEmployeeSuccessfully() {
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("John");
        employee.setEmail("john@mail.com");

        Department department = new Department();
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        //act
        employeeService.deleteEmployee(1L);

        //verify
        InOrder inOrder = inOrder(employeeRepository, auditLogService);
        inOrder.verify(employeeRepository).findById(1L);
        inOrder.verify(employeeRepository).deleteById(1L);
        inOrder.verify(auditLogService)
                .logAction("DELETE", "Employee", 1L);

        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldThrowExceptionWhenDeletingNonExistentEmployee() {
        when(employeeRepository.findById(99L))
                .thenReturn(Optional.empty());

        //act
        assertThrows(EmployeeNotFoundException.class, () ->
                employeeService.deleteEmployee(99L));

        verify(employeeRepository, never()).deleteById(99L);
        verify(employeeRepository).findById(99L);
        verifyNoInteractions(auditLogService);

    }

    @Test
    void shouldThrowExceptionWhenDeletingAndAuditlogFails() {
        //arrange
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("John");

        Department department = new Department();
        department.setId(1L);
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        doThrow(new RuntimeException("Audit log fails"))
                .when(auditLogService)
                .logAction("DELETE", "Employee", 1L);

        //assert and act
        assertThrows(RuntimeException.class, () ->
                employeeService.deleteEmployee(1L));

        //verify
        verify(employeeRepository).findById(1L);
        verify(employeeRepository).deleteById(1L);
        verify(auditLogService).logAction("DELETE", "Employee", 1L);

        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldThrowExceptionWhenDeleteByIdFails() {
        //arrange
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("John");

        Department department = new Department();
        department.setId(1L);
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        doThrow(new RuntimeException("Delete failed"))
                .when(employeeRepository)
                .deleteById(1L);

        // assert and act
        assertThrows(RuntimeException.class, () ->
                employeeService.deleteEmployee(1L));
        //verify

        verify(employeeRepository).findById(1L);
        verify(employeeRepository).deleteById(1L);
        verifyNoInteractions(auditLogService);

    }

    @Test
    void shouldThrowExceptionWhenEmployeeLookupFails() {
        when(employeeRepository.findById(1L))
                .thenThrow(new RuntimeException("Database unavailable"));
        //assert And act
        assertThrows(RuntimeException.class, () ->
                employeeService.deleteEmployee(1L));

        //verify
        verify(employeeRepository, never()).deleteById(1L);
        verifyNoInteractions(auditLogService);
        verify(employeeRepository).findById(1L);
    }

    @Test
    void shouldThrowExceptionWhenResponseMappingFails() {
        //arrange
        Employee employee = new Employee();
        employee.setId(1L);
        employee.setName("John");

        when(employeeRepository.findById(1L))
                .thenReturn(Optional.of(employee));

        //assert
        assertThrows(NullPointerException.class,
                () -> employeeService.deleteEmployee(1L));
        InOrder inOrder = inOrder(employeeRepository, auditLogService);

        //verify
        inOrder.verify(employeeRepository).findById(1L);
        inOrder.verify(employeeRepository).deleteById(1L);
        inOrder.verify(auditLogService).logAction("DELETE", "Employee", 1L);
        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldDeleteCorrectEmployee() {
        Employee employee = new Employee();
        employee.setId(15L);
        employee.setName("John");

        Department department = new Department();
        department.setId(1L);
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(15L))
                .thenReturn(Optional.of(employee));

        EmployeeResponse response = employeeService.deleteEmployee(employee.getId());

        assertEquals("John", response.getName());

        verify(auditLogService).logAction(eq("DELETE"), eq("Employee"), idArgumentCaptor.capture());
        assertEquals(15L, idArgumentCaptor.getValue());

        verify(employeeRepository).deleteById(15L);
        verify(employeeRepository, never()).save(any(Employee.class));
    }

    @Test
    void shouldLogCorrectEmployeeIdWhenDeleting() {

        Employee employee = new Employee();
        employee.setId(15L);
        employee.setName("John");

        Department department = new Department();
        department.setId(1L);
        department.setName("IT");

        employee.setDepartment(department);

        when(employeeRepository.findById(15L))
                .thenReturn(Optional.of(employee));

        //act
        employeeService.deleteEmployee(15L);

        verify(auditLogService).logAction(eq("DELETE"), eq("Employee"), idArgumentCaptor.capture());

        assertEquals(15L, idArgumentCaptor.getValue());

        verify(employeeRepository).deleteById(15L);
    }

    @Test
    void shouldLogCorrectIdsWhenDeletingMultipleEmployees() {
        //first employee
        Employee employee = new Employee();
        employee.setId(15L);
        employee.setName("John");
        Department department = new Department();
        department.setId(1L);
        department.setName("IT");
        employee.setDepartment(department);

        //second employee
        Employee employee2 = new Employee();
        employee2.setId(20L);
        employee2.setName("Henry");
        employee2.setDepartment(department);

        when(employeeRepository.findById(15L))
                .thenReturn(Optional.of(employee));
        when(employeeRepository.findById(20L))
                .thenReturn(Optional.of(employee2));

        //act
        employeeService.deleteEmployee(15L);
        employeeService.deleteEmployee(20L);

        verify(auditLogService, times(2)).logAction(eq("DELETE"), eq("Employee"), idArgumentCaptor.capture());

        List<Long> capturedIds = idArgumentCaptor.getAllValues();

        assertEquals(List.of(15L, 20L), capturedIds);

        verify(employeeRepository).findById(15L);
        verify(employeeRepository).findById(20L);
        verify(employeeRepository).deleteById(15L);
        verify(employeeRepository).deleteById(20L);

        verify(employeeRepository, never()).save(any(Employee.class));

    }

    @Test
    void shouldReturnEmployeeWithRequestedIdUsingThenAnswer() {
        when(employeeRepository.findById(anyLong()))
                .thenAnswer(invocation -> {
                    Long id = invocation.getArgument(0);

                    Employee employee = new Employee();
                    employee.setId(id);
                    employee.setName("John");

                    Department department = new Department();
                    department.setId(1L);
                    department.setName("IT");

                    employee.setDepartment(department);
                    return Optional.of(employee);
                });

        EmployeeResponse response = employeeService.getEmployeeById(25L);

        assertEquals(25L, response.getId());
        assertEquals("John", response.getName());

        verify(employeeRepository).findById(25L);
    }

    //findById(25L) should return John.
    //findById(30L) should return Mary.
    //Any other ID should return Optional.empty().
    @Test
    void shouldReturnDifferentEmployeesBasedOnRequestedId() {
        when(employeeRepository.findById(anyLong()))
                .thenAnswer(invocation -> {
                    Long id = invocation.getArgument(0);

                    Employee employee = new Employee();
                    employee.setId(25L);
                    employee.setName("John");
                    Department department = new Department();
                    department.setName("HR");
                    employee.setDepartment(department);

                    Employee employee2 = new Employee();
                    employee2.setId(30L);
                    employee2.setName("Mary");
                    employee2.setDepartment(department);

                    if (id.equals(25L)) {
                        return Optional.of(employee);
                    } else if (id.equals(30L)) {
                        return Optional.of(employee2);
                    } else {
                        return Optional.empty();
                    }
                });

        EmployeeResponse response1 = employeeService.getEmployeeById(25L);
        EmployeeResponse response2 = employeeService.getEmployeeById(30L);

        assertEquals("John", response1.getName());
        assertEquals(25L, response1.getId());

        assertEquals("Mary", response2.getName());
        assertEquals(30L, response2.getId());

        assertThrows(EmployeeNotFoundException.class, () ->
                employeeService.getEmployeeById(99L));


        verify(employeeRepository).findById(25L);
        verify(employeeRepository).findById(30L);
        verify(employeeRepository).findById(99L);
    }

    @Test
    void shouldFailAddEmployee() {
        Department department = new Department();
        department.setId(1L);
        department.setName("HR");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("John");
        request.setDepartmentId(1L);
        request.setSalary(50000.0);

        Employee employee = new Employee();
        employee.setName(request.getName());
        employee.setDepartment(department);


        when(departmentRepository.findById(1L))
                .thenReturn(Optional.of(department));

        when(employeeRepository.save(any(Employee.class)))
                .thenThrow(new RuntimeException("Database save failed"));

        //act
        assertThrows(RuntimeException.class,
                () -> employeeService.addEmployee(request)
        );
        //it means that there is interactions with the save method
        verify(employeeRepository).save(any(Employee.class));
        verifyNoInteractions(auditLogService);
    }

    @Test
    void shouldPropagateExceptionWhenAuditLoggingFailsAdd() {
       //arrange
        Department department = new Department();
        department.setId(1L);
        department.setName("HR");

        EmployeeRequest request = new EmployeeRequest();
        request.setName("John");
        request.setDepartmentId(1L);
        request.setSalary(50000.0);

        Employee employee = new Employee();
       // employee.setId(10L);
        employee.setName(request.getName());
        employee.setDepartment(department);

        when(departmentRepository.findById(1L))
                .thenReturn(Optional.of(department));
        when(employeeRepository.save(any(Employee.class)))
                .thenReturn(employee);

        doThrow(new RuntimeException("audit log failed"))
                .when(auditLogService)
                .logAction("CREATE", "Employee", employee.getId());

        //assert and act
        assertThrows(RuntimeException.class,
                () -> employeeService.addEmployee(request));

        //verify
        verify(departmentRepository).findById(1L);
        verify(employeeRepository).save(any(Employee.class));
        verify(auditLogService).logAction("CREATE", "Employee", employee.getId());

    }

    @Test
    void shouldPropagateExceptionWhenDepartmentFailsAdd(){
        EmployeeRequest request = new EmployeeRequest();
        request.setName("John");
        request.setDepartmentId(1L);
        request.setSalary(50000.0);

        when(departmentRepository.findById(1L))
                .thenThrow(new RuntimeException("database error occurred"));

        assertThrows(RuntimeException.class, ()->
                employeeService.addEmployee(request));

        //verify
        verify(departmentRepository).findById(1L);
        verify(employeeRepository, never()).save(any(Employee.class));
        verifyNoInteractions(auditLogService);

    }

    @Test
    void shouldAddEmployeeSuccessfully(){
        //arrange: create request
        EmployeeRequest request = new EmployeeRequest();
        request.setName("Kamau");
        request.setEmail("kamau@mail.com");
        request.setDepartmentId(1L);
        request.setSalary(100000.0);
        request.setPhoneNumber("0711155665");

        //arrange create department
        Department department =new Department();
        department.setId(1L);
        department.setName("IT");

        when(departmentRepository.findById(1L))
                .thenReturn(Optional.of(department));
        //simulate db persistense
        when(employeeRepository.save(any(Employee.class)))
                .thenAnswer(invocation ->{
                    Employee saved = invocation.getArgument(0);
                    saved.setId(1L);
                    return saved;
                });
        //act
        EmployeeResponse response = employeeService.addEmployee(request);

        //assert
        assertEquals(1L, response.getId());
        assertEquals("Kamau", response.getName());
        assertEquals("kamau@mail.com", response.getEmail());

        //verify
        verify(departmentRepository).findById(1L);
        verify(employeeRepository).save(any(Employee.class));
    }



}
