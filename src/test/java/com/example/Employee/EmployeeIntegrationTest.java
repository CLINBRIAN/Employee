package com.example.Employee;

import com.example.Employee.dto.*;
import com.example.Employee.model.Department;
import com.example.Employee.model.Employee;
import com.example.Employee.model.Role;
import com.example.Employee.model.User;
import com.example.Employee.repository.AuditLogRepository;
import com.example.Employee.repository.DepartmentRepository;
import com.example.Employee.repository.EmployeeRepository;
import com.example.Employee.repository.UserRepository;
import com.example.Employee.service.AuditLogService;
import com.example.Employee.service.DepartmentService;
import com.example.Employee.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import javax.crypto.SecretKey;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;


@AutoConfigureTestRestTemplate
@Testcontainers
@TestPropertySource(properties = {
        "jwt.secret=VGhpc0lzQUxvY2FsVGVzdFNlY3JldEtleUZvckpXVFQxMjM0NTY3ODkw",
//        "ADMIN_USERNAME=test-admin",
//        "ADMIN_PASSWORD=TestOnly_Admin_123!",
//        "ADMIN_EMPLOYEE_ID=1"
})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class EmployeeIntegrationTest {

    @Value("${jwt.secret}")
    String jwtSecret;

    @Autowired
    DataSource dataSource;
    @Autowired
    TestRestTemplate restTemplate; //to send real HTTP requests to endpoints during integration testing.
    @Autowired
    EmployeeRepository employeeRepository;
    @Autowired
    DepartmentRepository departmentRepository;
    @Autowired
    UserService userService;
    @Autowired
    UserRepository userRepository;
    @Autowired
    PasswordEncoder passwordEncoder;

    @MockitoSpyBean
    AuditLogService auditLogService;
    @Autowired
    AuditLogRepository auditLogRepository;

    @Autowired
    DepartmentService departmentService;

    @Autowired
    StringRedisTemplate stringRedisTemplate;

    @Autowired
    PlatformTransactionManager transactionManager; //this is for transaction boundary test, to manage transactions.

    @Container
    @ServiceConnection
    //to connect Spring Boot to the container. static means we are using one test container for the whole test class
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.0"); //"mysql:8.0", a docker container tag

    @Autowired
    JdbcTemplate jdbcTemplate; //to make it easier to execute SQL queries against a database using JDBC, without writing all the repetitive JDBC code yourself.

    // all tests begin from here
    @Test
    void applicationContextLoads() { //serves as a baseline sanity check to verify that the application's framework configuration, dependencies, and object graphs can initialize without errors
        assertTrue(mysql.isRunning());
    }

    //to check migration history
    @Test
    void inspectFlywayMigrations() {
        var migrations = jdbcTemplate.queryForList("SELECT version, description, type, success " +
                "FROM flyway_schema_history ORDER BY installed_rank");
        migrations.forEach(System.out::println);
    }

    //this method is for test clean up between all tests. removes data that has already been committed
    @BeforeEach
    void cleanDatabase() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            String catalog = connection.getCatalog();

            assertEquals("test", catalog, "Unsafe test database: expected catalog 'test'");
            assertTrue(url.contains(":" + mysql.getMappedPort(3306) + "/test"), "unsafe test database URL" + url);
        }
        jdbcTemplate.update("DELETE FROM users");
        jdbcTemplate.update("DELETE FROM employee");
        jdbcTemplate.update("DELETE FROM department");
    }

    @Test
    void inspectActualDatabaseConnection() throws Exception {
        try (Connection connection = dataSource.getConnection()) {

            DatabaseMetaData metaData = connection.getMetaData();

            System.out.println("ACTUAL JDBC URL: " + metaData.getURL());
            System.out.println("DATABASE USER: " + metaData.getUserName());
            System.out.println("DATABASE NAME: " + connection.getCatalog());
        }
    }

    @Test
    void createEmployeeThroughHttp() {
//Your User entity requires an employee link, so we save the employee first
//and then associate it with the admin. The password is BCrypt-encoded so the real login process can authenticate it.
        // Create the employee linked to the test admin.
        var department = new Department();
        department.setName("Test Admin Department");
        department = departmentRepository.save(department);

        Employee adminEmployee = new Employee(
                "Test Admin",
                "test-admin@example.com",
                department,
                5000
        );
        adminEmployee = employeeRepository.save(adminEmployee);

        var admin = new User();
        admin.setUsername("test-admin");
        admin.setPassword(passwordEncoder.encode("TestOnly_Admin_123!"));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setEmployee(adminEmployee);
        userRepository.save(admin);

// create credentials → send login request → verify success → capture the JWT.
        var loginRequest = new LoginRequest();              //creates a login request object
        loginRequest.setUsername("test-admin");             //provide the test admin’s credentials.
        loginRequest.setPassword("TestOnly_Admin_123!");

        var loginResponse = restTemplate.postForEntity(  //sends an actual HTTP POST request to /login with those credentials
                "/login",                                //and expects a String response containing the JWT
                loginRequest,
                String.class
        );
        assertEquals(200, loginResponse.getStatusCode().value());  //verifies login returned HTTP 200 (OK).
        assertNotNull(loginResponse.getBody());           //checks that the response body isn't null.

        String token = loginResponse.getBody();  //stores the returned JWT for subsequent authenticated requests.
        System.out.println("JWT login success");

        //we’ll use the JWT to send an authenticated POST /department request,
        // then use the returned department ID to create an employee through POST /employees.
        // We’ll verify the response is 201 Created and the employee details are correct.

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        DepartmentRequest request = new DepartmentRequest();
        request.setName("Test Department");

        HttpEntity<DepartmentRequest> departmentRequest = new HttpEntity<>(request, headers);

        var departmentResponse = restTemplate.postForEntity(
                "/department",
                departmentRequest,
                DepartmentResponse.class
        );
        System.out.println("STATUS: " + departmentResponse.getStatusCode());
        System.out.println("BODY: " + departmentResponse.getBody());

        assertEquals(201, departmentResponse.getStatusCode().value());
        assertNotNull(departmentResponse.getBody());

        Long departmentId = departmentResponse.getBody().getId();

        //We create the object first, set its name, then send it with the authorization headers.

        // finishing integration test by creating an employee through the real POST /employees endpoint.
        var employeeRequest = new EmployeeRequest();
        employeeRequest.setName("Jane test");
        employeeRequest.setEmail("jane.test@gmail.com");
        employeeRequest.setDepartmentId(departmentId);
        employeeRequest.setSalary(450000.0);
        employeeRequest.setPhoneNumber("0711465362");

        HttpEntity<EmployeeRequest> employeeHttpRequest = new HttpEntity<>(employeeRequest, headers);

        var employeeResponse = restTemplate.postForEntity(
                "/employees",
                employeeHttpRequest,
                EmployeeResponse.class
        );
        assertEquals(201, employeeResponse.getStatusCode().value());
        assertNotNull(employeeResponse.getBody());
        assertEquals("Jane test", employeeResponse.getBody().getName());
        assertEquals("jane.test@gmail.com", employeeResponse.getBody().getEmail());
        assertEquals("Test Department", employeeResponse.getBody().getDepartment());

        System.out.println("EMPLOYEE created successfully via HTTP");

    }

    @Test
    void shouldRejectEmployeeCreationWithoutAuthorization() {
        Department department = new Department();
        department.setName("test tech department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "Test user ",
                "test@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("Test name");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        var request = new LoginRequest();
        request.setUsername("Test name");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        DepartmentRequest request2 = new DepartmentRequest();
        request2.setName("Test department 2");

        HttpEntity<DepartmentRequest> requestDepartment = new HttpEntity<>(request2, headers);

        var response2 = restTemplate.postForEntity(
                "/department",
                requestDepartment,
                DepartmentResponse.class
        );
        assertEquals(403, response2.getStatusCode().value());
        assertNotNull(response2.getBody());
        Long departmentId2 = response2.getBody().getId();

        EmployeeRequest employeeRequest = new EmployeeRequest();
        employeeRequest.setName("Employee 2");
        employeeRequest.setEmail("ee@mail.com");
        employeeRequest.setDepartmentId(departmentId2);
        employeeRequest.setSalary(65200.0);
        employeeRequest.setPhoneNumber("01359966888");

        HttpEntity<EmployeeRequest> httpEntity = new HttpEntity<>(employeeRequest, headers);

        var employeeResponse = restTemplate.postForEntity(
                "/employees",
                httpEntity,
                EmployeeResponse.class
        );
        assertEquals(403, employeeResponse.getStatusCode().value());
        assertNotNull(employeeResponse.getBody());

        System.out.println(employeeResponse.getStatusCode().value());
    }

    @Test
    void shouldRejectEmployeeWithInvalidEmail() {
        // Obtain a valid admin JWT using your existing login setup first.
        // Then send an EmployeeRequest with an invalid email.
        var department = new Department();
        department.setName("Test Admin Department");
        department = departmentRepository.save(department);

        Employee adminEmployee = new Employee(
                "Test Admin 2",
                "test-admin2@example.com",
                department,
                5000
        );
        adminEmployee = employeeRepository.save(adminEmployee);

        var admin = new User();
        admin.setUsername("test-admin-2");
        admin.setPassword(passwordEncoder.encode("TestOnly_Admin_123!"));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setEmployee(adminEmployee);
        userRepository.save(admin);

        var loginRequest = new LoginRequest();
        loginRequest.setUsername("test-admin-2");
        loginRequest.setPassword("TestOnly_Admin_123!");

        var loginResponse = restTemplate.postForEntity(
                "/login",
                loginRequest,
                String.class
        );
        assertEquals(200, loginResponse.getStatusCode().value());
        assertNotNull(loginResponse.getBody());

        String token = loginResponse.getBody();
        System.out.println("JWT login success");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        DepartmentRequest request = new DepartmentRequest();
        request.setName("Test Department");

        HttpEntity<DepartmentRequest> departmentRequest = new HttpEntity<>(request, headers);

        var departmentResponse = restTemplate.postForEntity(
                "/department",
                departmentRequest,
                DepartmentResponse.class
        );
        assertEquals(201, departmentResponse.getStatusCode().value());
        assertNotNull(departmentResponse.getBody());

        Long departmentId = departmentResponse.getBody().getId();

        var employeeRequest = new EmployeeRequest();
        employeeRequest.setName("Ten test");
        employeeRequest.setEmail("ten.testgmail.com");
        employeeRequest.setDepartmentId(departmentId);
        employeeRequest.setSalary(450000.0);
        employeeRequest.setPhoneNumber("0711465362");

        HttpEntity<EmployeeRequest> requestHttpEntity = new HttpEntity<>(employeeRequest, headers);

        var response = restTemplate.postForEntity(
                "/employees",
                requestHttpEntity,
                String.class
        );
        assertEquals(400, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println(response.getStatusCode().value());

    }

    @Test
    void shouldRejectEmployeeWithInvalidDepartmentId() {
        // Obtain a valid admin JWT using your existing login setup first.
        // Then send an EmployeeRequest with an invalid email.
        var department = new Department();
        department.setName("Test Admin Department");
        department = departmentRepository.save(department);

        Employee adminEmployee = new Employee(
                "Test Admin 3",
                "test-admin3@example.com",
                department,
                5000
        );
        adminEmployee = employeeRepository.save(adminEmployee);

        var admin = new User();
        admin.setUsername("test-admin3");
        admin.setPassword(passwordEncoder.encode("TestOnly_Admin_123!"));
        admin.setRole(Role.SUPER_ADMIN);
        admin.setEmployee(adminEmployee);
        userRepository.save(admin);

        var loginRequest = new LoginRequest();
        loginRequest.setUsername("test-admin3");
        loginRequest.setPassword("TestOnly_Admin_123!");

        var loginResponse = restTemplate.postForEntity(
                "/login",
                loginRequest,
                String.class
        );
        assertEquals(200, loginResponse.getStatusCode().value());
        assertNotNull(loginResponse.getBody());

        String token = loginResponse.getBody();
        System.out.println("JWT login success");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        DepartmentRequest request = new DepartmentRequest();
        request.setName("Test Department");

        HttpEntity<DepartmentRequest> departmentRequest = new HttpEntity<>(request, headers);

        var departmentResponse = restTemplate.postForEntity(
                "/department",
                departmentRequest,
                DepartmentResponse.class
        );
        assertEquals(201, departmentResponse.getStatusCode().value());
        assertNotNull(departmentResponse.getBody());

        Long departmentId = 151L;//departmentResponse.getBody().getId();

        var employeeRequest = new EmployeeRequest();
        employeeRequest.setName("Ten1 test");
        employeeRequest.setEmail("ten1@testgmail.com");
        employeeRequest.setDepartmentId(departmentId);
        employeeRequest.setSalary(450000.0);
        employeeRequest.setPhoneNumber("0711465362");

        HttpEntity<EmployeeRequest> requestHttpEntity = new HttpEntity<>(employeeRequest, headers);

        var response = restTemplate.postForEntity(
                "/employees",
                requestHttpEntity,
                String.class
        );
        assertEquals(404, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println(response.getStatusCode().value());

    }

    @Test
    void shouldAllowUserToPatchOwnEmployeeDetails() {
        Department department = new Department();
        department.setName("own patch department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "own patch user ",
                "test@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("own patch user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        var request = new LoginRequest();
        request.setUsername("own patch user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        EmployeeProfileUpdateRequest patchRequest = new EmployeeProfileUpdateRequest();
        patchRequest.setEmail("test110@mail.com");

        HttpEntity<EmployeeProfileUpdateRequest> httpEntity = new HttpEntity<>(patchRequest, headers);

        var response1 = restTemplate.exchange(
                "/employees/me",
                HttpMethod.PATCH,
                httpEntity,
                String.class
        );
        assertEquals(200, response1.getStatusCode().value());

        Employee updatedEmployee = employeeRepository.findById(employee.getId()).orElseThrow();

        assertEquals("test110@mail.com", updatedEmployee.getEmail());

        System.out.println(response1.getBody());

    }

    @Test
    void shouldRejectUserPatchingAnotherEmployeesDetails() {
        //the first user creation
        Department department = new Department();
        department.setName("first patch department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "first patch user",
                "test1@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("first patch user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        //the second user creation

        Department department1 = new Department();
        department1.setName("second patch department");
        department1 = departmentRepository.save(department1);

        Employee employee1 = new Employee(
                "second patch user ",
                "test2@mail.com",
                department1,
                55000
        );
        employee1 = employeeRepository.save(employee1);

        User user1 = new User();
        user1.setUsername("second patch user");
        user1.setPassword(passwordEncoder.encode("123"));
        user1.setRole(Role.USER);
        user1.setEmployee(employee1);
        userRepository.save(user1);

        var request = new LoginRequest();
        request.setUsername("first patch user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        EmployeePatchRequest patchRequest = new EmployeePatchRequest();
        patchRequest.setEmail("test200@gmail.com");

        HttpEntity<EmployeePatchRequest> httpEntity = new HttpEntity<>(patchRequest, headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee1.getId(),
                HttpMethod.PATCH,
                httpEntity,
                String.class
        );
        assertEquals(403, response1.getStatusCode().value());

        Employee updatedEmployee = employeeRepository.findById(employee1.getId()).orElseThrow();

        assertEquals("test2@mail.com", updatedEmployee.getEmail());
        System.out.println(response1.getStatusCode().value());
        System.out.println(updatedEmployee.getEmail());
    }

    @Test
    void shouldAllowpatchEmployeeByAdmin() {
        //creation of Admin user
        var department = new Department();
        department.setName("Test Admin Department");
        department = departmentRepository.save(department);

        Employee adminEmployee = new Employee(
                "Test Admin2",
                "test-admin2@example.com",
                department,
                50000
        );
        adminEmployee = employeeRepository.save(adminEmployee);

        var admin = new User();
        admin.setUsername("admin2");
        admin.setPassword(passwordEncoder.encode("123!"));
        admin.setRole(Role.ADMIN);
        admin.setEmployee(adminEmployee);
        userRepository.save(admin);

        //creation of a Normal user
        Department department1 = new Department();
        department1.setName("user patch department");
        department1 = departmentRepository.save(department1);

        Employee employee = new Employee(
                "normal user patch",
                "test1@mail.com",
                department1,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("normal user patch");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setUsername("admin2");
        loginRequest.setPassword("123!");

        var response = restTemplate.postForEntity(
                "/login",
                loginRequest,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        EmployeePatchRequest request = new EmployeePatchRequest();
        request.setEmail("test100@mail.com");

        HttpEntity<EmployeePatchRequest> httpEntity = new HttpEntity<>(request, headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee.getId(),
                HttpMethod.PATCH,
                httpEntity,
                String.class
        );

        assertEquals(200, response1.getStatusCode().value());
        assertNotNull(response1.getBody());

        Employee updatedEmployee = employeeRepository.findById(employee.getId()).orElseThrow();

        assertEquals("test100@mail.com", updatedEmployee.getEmail());
        System.out.println(updatedEmployee.getEmail());
        System.out.println(response1.getStatusCode().value());

    }

    @Test
    void shouldRejectUserUpdatingAnotherEmployeesDetails() {
        Department department = new Department();
        department.setName("first patch department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "first update user",
                "test@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("first update user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        //the second user creation

        Department department1 = new Department();
        department1.setName("second update department");
        department1 = departmentRepository.save(department1);

        Employee employee1 = new Employee(
                "second update user ",
                "test2@mail.com",
                department1,
                55000
        );
        employee1 = employeeRepository.save(employee1);

        User user1 = new User();
        user1.setUsername("second update user");
        user1.setPassword(passwordEncoder.encode("123"));
        user1.setRole(Role.USER);
        user1.setEmployee(employee1);
        userRepository.save(user1);

        //login
        var request = new LoginRequest();
        request.setUsername("first update user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        EmployeeRequest request1 = new EmployeeRequest();
        request1.setName("2nd update user");
        request1.setEmail("test22@mail.com");
        request1.setSalary(56000.0);
        request1.setDepartmentId(department1.getId());
        request1.setPhoneNumber("0722255222");

        HttpEntity<EmployeeRequest> httpEntity = new HttpEntity<>(request1, headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee1.getId(),
                HttpMethod.PUT,
                httpEntity,
                String.class
        );
        assertEquals(403, response1.getStatusCode().value());

        Employee updateEmployee = employeeRepository.findById(employee1.getId()).orElseThrow();
        assertEquals("test2@mail.com", updateEmployee.getEmail());

        System.out.println(response1.getStatusCode().value());
        System.out.println(updateEmployee.getEmail());

    }

    @Test
    void shouldRejectUserDeletingAnotherEmployeesDetails() {
        //the first user creation
        Department department = new Department();
        department.setName("first patch department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "first delete user",
                "test1@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("first delete user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        //the second user creation

        Department department1 = new Department();
        department1.setName("second delete department");
        department1 = departmentRepository.save(department1);

        Employee employee1 = new Employee(
                "second delete user ",
                "test2@mail.com",
                department1,
                55000
        );
        employee1 = employeeRepository.save(employee1);

        User user1 = new User();
        user1.setUsername("second delete user");
        user1.setPassword(passwordEncoder.encode("123"));
        user1.setRole(Role.USER);
        user1.setEmployee(employee1);
        userRepository.save(user1);

        //login now
        var loginRequest = new LoginRequest();
        loginRequest.setUsername("first delete user");
        loginRequest.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                loginRequest,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        HttpEntity<EmployeeRequest> requestHttpEntity = new HttpEntity<>(headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee1.getId(),
                HttpMethod.DELETE,
                requestHttpEntity,
                String.class
        );

        assertEquals(403, response1.getStatusCode().value());
        assertTrue(employeeRepository.existsById(employee1.getId()));

        System.out.println(employeeRepository.existsById(employee1.getId()));
    }

    @Test
    void shouldAllowAdminDeletingEmployee() {
        //creation of admin
        var department = new Department();
        department.setName("Test Admin Department");
        department = departmentRepository.save(department);

        Employee adminEmployee = new Employee(
                "admin",
                "admin14@example.com",
                department,
                5000
        );
        adminEmployee = employeeRepository.save(adminEmployee);

        var admin = new User();
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode("123"));
        admin.setRole(Role.ADMIN);
        admin.setEmployee(adminEmployee);
        userRepository.save(admin);

        //user to delete
        Department department1 = new Department();
        department1.setName("second todelete department");
        department1 = departmentRepository.save(department1);

        Employee employee = new Employee(
                "todelete user",
                "test220@mail.com",
                department1,
                55000
        );
        employee = employeeRepository.save(employee);

        var loginRequest = new LoginRequest();
        loginRequest.setUsername("admin");
        loginRequest.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                loginRequest,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        HttpEntity<EmployeeRequest> requestHttpEntity = new HttpEntity<>(headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee.getId(),
                HttpMethod.DELETE,
                requestHttpEntity,
                String.class
        );
        assertEquals(200, response1.getStatusCode().value());

        assertFalse(employeeRepository.existsById(employee.getId()));


    }

    //tests for Transaction boundary
    @Test
    void transactionRollsBackWhenRuntimeExceptionOccurs() {
        String departmentName = "Rollback Test Department";

        //to execute a block of code inside a database transaction programmatically, without manually calling begin, commit, and rollback.
        //or Programmatically executes code inside a managed transaction.
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        //The insert happens inside the transaction.
        assertThrows(RuntimeException.class, () ->
                transactionTemplate.execute(status -> {
                    jdbcTemplate.update("INSERT INTO department (name) VALUES (?)", departmentName);
                    //The exception triggers rollback.
                    throw new RuntimeException("Simulated failure");
                }));

        //The final query confirms that the inserted department is absent.
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM department WHERE name=(?)", Integer.class, departmentName
        );

        assertEquals(0, count); //0 means the returned department row is absent
    }

    @Test
    void createUserIsRolledBackWhenOuterTransactionFails() {
        Department department = new Department();
        department.setName("Rollback User Department");
        department = departmentRepository.save(department);

        var employee = new Employee(
                "Rollback User Employee",
                "rollback.user@mail.com",
                department,
                50000
        );
        employee = employeeRepository.save(employee);

        Long employeeId = employee.getId();

        var request = new UserRequest();
        request.setUsername("rollback-test-user");
        request.setPassword("123");
        request.setEmployeeId(employeeId);

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        assertThrows(RuntimeException.class, () ->
                transactionTemplate.execute(status -> {
                    userService.createUser(request);

                    throw new RuntimeException("Simulated failure");
                }));
        assertFalse(userRepository.findByUsername("rollback-test-user").isPresent());

    }

    @Test
    void employeeAndDepartmentAreRolledBackWhenTransactionFails() {

        //AtomicReference lets us retain the generated IDs from inside the lambda so we can verify the records afterward
        AtomicReference<Long> departmentId = new AtomicReference<>();
        AtomicReference<Long> employeeId = new AtomicReference<>();

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        assertThrows(RuntimeException.class, () ->
                transactionTemplate.execute(status -> {

                    Department department = new Department();
                    department.setName("Rolled back department");
                    department = departmentRepository.save(department);
                    departmentId.set(department.getId());

                    Employee employee = new Employee(
                            "Rolledback Test Employee",
                            "rolledbackemployee@maill.com",
                            department,
                            500000
                    );
                    employee = employeeRepository.save(employee);
                    employeeId.set(employee.getId());

                    throw new RuntimeException("simulated failure");
                }));

        assertTrue(employeeRepository.findById(employeeId.get()).isEmpty());
        assertTrue(departmentRepository.findById(departmentId.get()).isEmpty());

    }

    @Test
    void shouldRejectRequestWithInvalidJwt() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("invalid.jwt.token");

        HttpEntity<Void> request = new HttpEntity<>(headers);

        var response = restTemplate.exchange(
                "/employees",
                HttpMethod.GET,
                request,
                String.class
        );
        assertEquals(401, response.getStatusCode().value());

    }

    @Test
        //GET /employees
    void shouldRejectRequestWithoutJwt() {
        var response = restTemplate.getForEntity(
                "/employees",
                String.class
        );
        assertEquals(401, response.getStatusCode().value());
    }

    @Test
    void shouldRejectExpiredJwt() {

        String secret = jwtSecret;

        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));

        String expiredToken = Jwts.builder()
                .subject("admin")
                .claim("role", "SUPER_ADMIN")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000)) //one minute ago
                .signWith(key)
                .compact();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(expiredToken);

        HttpEntity<Void> request = new HttpEntity<>(headers);

        var response = restTemplate.exchange(
                "/employees",
                HttpMethod.GET,
                request,
                String.class
        );
        assertEquals(401, response.getStatusCode().value());
    }

    @Test
    void shouldAllowUserToGetOwnEmployeeDetails() {
        Department department = new Department();
        department.setName("department for Get");
        department = departmentRepository.save(department);

        var employee = new Employee(
                "get user",
                "duser@gmail.com",
                department,
                60000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("get-user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);
        userRepository.save(user);

        LoginRequest request = new LoginRequest();
        request.setUsername("get-user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        System.out.println("login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        HttpEntity<Void> httpEntity = new HttpEntity<>(headers);

        var response2 = restTemplate.exchange(
                "/employees/me",
                HttpMethod.GET,
                httpEntity,
                EmployeeResponse.class
        );
        assertEquals(200, response2.getStatusCode().value());
        assertNotNull(response2.getBody());

        assertEquals(employee.getId(), response2.getBody().getId());

        System.out.println("SUCCESS: User retrieved their own employee details.");

    }

    @Test
    void shouldRejectUserGettingAnotherEmployeesDetails() {
        Department department = new Department();
        department.setName("get department");
        department = departmentRepository.save(department);

        Employee employee = new Employee(
                "first get user",
                "test10@mail.com",
                department,
                45000
        );
        employee = employeeRepository.save(employee);

        User user = new User();
        user.setUsername("first-get-user");
        user.setPassword(passwordEncoder.encode("123"));
        user.setRole(Role.USER);
        user.setEmployee(employee);

        userRepository.save(user);

        //the second user creation

        Department department1 = new Department();
        department1.setName("second get department");
        department1 = departmentRepository.save(department1);

        Employee employee1 = new Employee(
                "second get user",
                "test21@mail.com",
                department1,
                55000
        );
        employee1 = employeeRepository.save(employee1);

        //login
        var request = new LoginRequest();
        request.setUsername("first-get-user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());

        System.out.println("JWT login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        HttpEntity<Void> httpEntity = new HttpEntity<>(headers);

        var response1 = restTemplate.exchange(
                "/employees/" + employee1.getId(),
                HttpMethod.GET,
                httpEntity,
                String.class
        );
        assertEquals(403, response1.getStatusCode().value());
        assertNotNull(response1.getBody());

        System.out.println("sorry failed to get this data. Error: " + response1.getStatusCode().value());
    }

    @Test
    void auditLogShouldRollbackWhenTransactionFails() {
        long countBefore = auditLogRepository.count();

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        assertThrows(RuntimeException.class, () ->
                transactionTemplate.executeWithoutResult(status -> {
                    auditLogService.logAction("TEST", "EMPLOYEE", -99L);

                    throw new RuntimeException("Force Rollback");
                }));
        assertEquals(countBefore, auditLogRepository.count());
        System.out.println("PASS: Audit log rolled back successfully.");
    }

    @Test
    void auditLogEmployeeShouldRollbackWhenUpdateTransactionFails() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        AtomicReference<Long> departmentId = new AtomicReference<>();
        AtomicReference<Long> employeeId = new AtomicReference<>();

        transactionTemplate.execute(status -> {

            Department department = new Department();
            department.setName("Rollback User Department");
            department = departmentRepository.save(department);
            departmentId.set(department.getId());

            var employee = new Employee(
                    "Rollback User Employee",
                    "rollback.user@mail.com",
                    department,
                    50000
            );
            employee = employeeRepository.save(employee);
            employeeId.set(employee.getId());

            var user = new User();
            user.setUsername("user");
            user.setPassword(passwordEncoder.encode("123"));
            user.setRole(Role.ADMIN);
            user.setEmployee(employee);
            userRepository.save(user);

            return null;
        });

        var request = new LoginRequest();
        request.setUsername("user");
        request.setPassword("123");

        var response = restTemplate.postForEntity(
                "/login",
                request,
                String.class
        );
        assertEquals(200, response.getStatusCode().value());

        System.out.println("login success");
        String token = response.getBody();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        EmployeeRequest request1 = new EmployeeRequest();
        request1.setName("updated User Employee");
        request1.setEmail("rollback1.user@mail.com");
        request1.setDepartmentId(departmentId.get());
        request1.setSalary(50000.0);


        HttpEntity<EmployeeRequest> httpEntity = new HttpEntity<>(request1, headers);

        //The most important part: force the failure
        Long empId = employeeId.get();
        transactionTemplate.executeWithoutResult(status ->
                doAnswer(invocation -> {   //doAnswer()- tells Mockito what should happen when the specified method is called, INSERT A FAILURE.
                    invocation.callRealMethod();
                    throw new RuntimeException("force transaction rollback");
                }).when(auditLogService).logAction(eq("UPDATE"), eq("Employee"), eq(empId)
                )
        );

        ////what happens :
        // EmployeeService.updateEmployee() starts its transaction.
        //The Employee's fields are changed.
        //auditLogService.logAction() runs inside that same transaction.
        //The configured exception is thrown.   ->the one executed above using mockito
        //The exception escapes the update method, so Spring rolls back the transaction.

        long auditBefore = auditLogRepository.count();
        var updateResponse = restTemplate.exchange(
                "/employees/" + empId,
                HttpMethod.PUT,
                httpEntity,
                String.class
        );

        //You expect a 5xx HTTP response because the forced exception interrupts the update. The error log you saw is therefore expected.
        assertTrue(updateResponse.getStatusCode().is5xxServerError(),
                "Expected a server error when audit logging forces rollback");

        //The number of audit records after the request must equal the number before it.
        assertEquals(auditBefore, auditLogRepository.count());

        Employee freshEmployee = employeeRepository.findById(employeeId.get()).orElseThrow();
        assertEquals("Rollback User Employee", freshEmployee.getName());
        System.out.println("audit log and update employee both successfully rolled back ");

    }

    @Test
    void inspectEmployeeSalaryDepartmentIndex() {
        List<Map<String, Object>> indexes = jdbcTemplate.queryForList(
                "SHOW INDEX FROM employee WHERE Key_name = ?",
                "idx_employee_salary_department"
        );

        System.out.println("Employee index: " + indexes);
    }

    //Add the timeout integration test
    @Test
    void updateDepartmentShouldTimeoutWhenRedisLockIsAlreadyHeld() {
        //create a department in MySQL
        Department department = new Department();
        department.setName("Engineering");

        Department savedDepartment = departmentRepository.saveAndFlush(department);

        //manually acquire the same redis lock used by DepartmentService
        String lockKey = "lock.departments:" + savedDepartment.getId();
        String lockToken = UUID.randomUUID().toString();

        boolean lockCreated = stringRedisTemplate.opsForValue()
                .setIfAbsent(lockKey, lockToken, Duration.ofMinutes(5));

        assertTrue(Boolean.TRUE.equals(lockCreated));

        try {
            //prepare the update request to acquire the lock
            DepartmentRequest request = new DepartmentRequest();
            request.setName("updated Engineering");

            //measure how long updatedDepartment waits
            long start = System.nanoTime();
            assertThrows(IllegalStateException.class, () ->
                    departmentService.updateDepartment(savedDepartment.getId(), request));

            long elapseMillis = Duration.ofNanos(System.nanoTime() - start).toMillis();

            //verify that it waited approximately 5 secs
            assertTrue(elapseMillis >= 5000, "Expected the lock acquisition to time out after 5 secs");

            //verify that MySQL was not updated
            Department unchanged = departmentRepository.findById(savedDepartment.getId()).orElseThrow();

            assertEquals("Engineering", unchanged.getName());
        } finally { //finally is about guaranteed cleanup, not preventing the update from succeeding.
            //remove the test lock
            stringRedisTemplate.delete(lockKey);
        }
    }

    //smoke test concurrency in  updateDepartment
    @Test
    void concurrentUpdatesToSameDepartmentShouldCompleteSuccessfully() throws Exception {
        Department department = new Department();
        department.setName("Engineering");
        Department savedDepartment = departmentRepository.saveAndFlush(department);

        ExecutorService executor = Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);  //	Coordinates when threads proceed
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<DepartmentResponse> firstUPdate = executor.submit(() -> {
                ready.countDown(); //ensures both worker threads are prepared before we start.
                start.await();     //ensures both worker threads wait until the main test releases them together., Wait until the countdown reaches zero.

                DepartmentRequest request = new DepartmentRequest();
                request.setName("Research");

                return departmentService.updateDepartment(savedDepartment.getId(), request);

            });

            Future<DepartmentResponse> secondUpdate = executor.submit(() -> {
                ready.countDown(); //ensures both worker threads are prepared before we start.
                start.await();     //ensures both worker threads wait until the main test releases them together., Wait until the countdown reaches zero.

                DepartmentRequest request = new DepartmentRequest();
                request.setName("Finance");

                return departmentService.updateDepartment(savedDepartment.getId(), request);
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));

            //release both threads at nearly same time
            start.countDown();

            assertEquals("Research", firstUPdate.get(15, TimeUnit.SECONDS).getName());
            assertEquals("Finance", secondUpdate.get(15, TimeUnit.SECONDS).getName());

            Department updated = departmentRepository.findById(savedDepartment.getId()).orElseThrow();

            assertTrue(
                    updated.getName().equals("Research") ||
                            updated.getName().equals("Finance")
            );
        } finally {
            executor.shutdownNow();
        }
    }

    //concurrent updates verification with redis lock
    @Test
    void secondUpdateShouldWaitUntilFirstLockIsReleased() throws Exception {
        Department department = new Department();
        department.setName("Engineering");
        Department savedDepartment = departmentRepository.saveAndFlush(department);

        String lockKey = "lock.departments:" + savedDepartment.getId();
        String lockToken = UUID.randomUUID().toString();

        boolean lockCreated = stringRedisTemplate.opsForValue()  // setIfAbsent() means:- If the Redis key does not exist, create it with our token.- If the key already exists, do not overwrite it.
                .setIfAbsent(lockKey, lockToken, Duration.ofMinutes(5));

        assertTrue(Boolean.TRUE.equals(lockCreated)); //ensure the test actually granted the lock before proceeding
        //We want our test to act as Request A's lock owner. The actual service call from Request B will then encounter the existing lock and have to wait.

        //simulate Request B attempting to update the department while our test is holding the Redis lock.
        ExecutorService executor = Executors.newSingleThreadExecutor();

        //add a signal that request B has started executing
        CountDownLatch requestStarted = new CountDownLatch(1);
        try {


            Future<DepartmentResponse> secondUpdate = executor.submit(() -> {
                requestStarted.countDown(); //Signal that Request B has started
                DepartmentRequest request = new DepartmentRequest();
                request.setName("Finance");

                return departmentService.updateDepartment(savedDepartment.getId(), request);
            });
            // Wait for Request B to start
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
            // Verify Request B hasn't completed while lock is held
            Thread.sleep(200);
            assertFalse(secondUpdate.isDone());

            // Release Request A's lock
            stringRedisTemplate.delete(lockKey);
            //Now that the lock has been released, Request B should be able to acquire it and complete its update.
            try {
                DepartmentResponse response = secondUpdate.get(10, TimeUnit.SECONDS);
                assertEquals("Finance", response.getName());
            } catch (TimeoutException e) {
                secondUpdate.cancel(true);
                throw e;
            }

            // Verify MySQL was updated
            Department updated = departmentRepository.findById(savedDepartment.getId()).orElseThrow();
            assertEquals("Finance", updated.getName());
        } finally {
            // Clean up test resources
            stringRedisTemplate.delete(lockKey);
            executor.shutdownNow();
        }
    }

    //redis lock renewal
    @Test
    void redisLockShouldBeRenewedWhileDepartmentUpdateIsWaiting() throws Exception {
        Department department = new Department();
        department.setName("Engineering");
        Department savedDepartment = departmentRepository.saveAndFlush(department);

        String lockKey = "lock.departments:" + savedDepartment.getId();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        AtomicReference<Future<DepartmentResponse>> updatedFuture = new AtomicReference<>();

        TransactionTemplate rowLockTransation = new TransactionTemplate(transactionManager);
        rowLockTransation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        try {
            rowLockTransation.executeWithoutResult(status -> {
                //hold the MYSQL row lock
                jdbcTemplate.queryForObject(
                        "SELECT id FROM department WHERE id =? FOR UPDATE", //locking the MYSQL row
                        Long.class,
                        savedDepartment.getId()
                );

                //start the actual service update in another thread.
                Future<DepartmentResponse> future = executor.submit(() -> {
                    DepartmentRequest request = new DepartmentRequest();
                    request.setName("Research");

                    return departmentService.updateDepartment(savedDepartment.getId(), request);
                });

                updatedFuture.set(future);


                //wait until the service has acquired its redis lock
                long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();

                //keep re-trying if redis lock doesnt exist
                while (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)
                        && System.nanoTime() < deadline)) {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        throw new RuntimeException(e);
                    }
                }
                //Confirm the Redis lock exists,
                assertTrue(Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)),
                        "Expected the service to acquire the redis lock");

                //Keep MySQL blocking the update for 12 seconds.
                try {
                    Thread.sleep(12_000);  //inside the service would artificially delay production code.
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }

                //Check Redis TTL. It should have been extended by the scheduler
                Long remainingTtl = stringRedisTemplate.getExpire(lockKey, TimeUnit.SECONDS);

                //after 12 seconds the original 30-second lock would have roughly 18 seconds remaining.
                // With a successful renewal at the 10-second mark, it should have roughly 28 seconds remaining.
                assertTrue(remainingTtl != null && remainingTtl > 20,
                        "Expected redis lock to have been renewed. Remaining TTL: " + remainingTtl);

            });
            //MYSQL row lock is now released, so the update can finish since the db transaction is over

            //updateFuture.get() retrieves the Future representing our worker's PUT operation.
            //.get(10, TimeUnit.SECONDS) waits up to 10 seconds for that PUT operation to finish and return its DepartmentResponse.
            DepartmentResponse response = updatedFuture.get().get(10, TimeUnit.SECONDS);

            assertEquals("Research", response.getName());

            Department updated = departmentRepository.findById(savedDepartment.getId()).orElseThrow();
            assertEquals("Research", updated.getName());

            //to approve that the redis lock is released already
            assertFalse(Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)), "" +
                    "Redis lock should be released after the update");

        } finally {
            Future<DepartmentResponse> future = updatedFuture.get();
//We attempt to stop the worker if it is still running and shut down the executor.
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
            executor.shutdownNow();
        }
    }

    //if the renewal fails
    @Test
    void updateDepartmentShouldAbortWhenRedisLockIsLost() throws Exception {
        Department department = new Department();
        department.setName("Engineering");
        Department savedDepartment = departmentRepository.saveAndFlush(department);

        String lockKey = "lock.departments:" + savedDepartment.getId();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        AtomicReference<Future<DepartmentResponse>> updatedFuture = new AtomicReference<>();

        TransactionTemplate rowLockTransaction = new TransactionTemplate(transactionManager);
        rowLockTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        try {
            rowLockTransaction.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject(
                        "SELECT id FROM department WHERE id = ? FOR UPDATE",
                        Long.class,
                        savedDepartment.getId()
                );

                Future<DepartmentResponse> future = executor.submit(() -> {
                    DepartmentRequest request = new DepartmentRequest();
                    request.setName("Research");

                    return departmentService.updateDepartment(savedDepartment.getId(), request);
                });
                updatedFuture.set(future);

                long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();

                while (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)) &&
                        System.nanoTime() < deadline) {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Test interrupted", e);
                    }
                }
                assertTrue(Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)));

                //simulate loss of lock ownership
                stringRedisTemplate.delete(lockKey);

                //Allow the scheduled renewal to detect the lost lock

                try {
                    Thread.sleep(12_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Test interrupted", e);
                }

            });
            Future<DepartmentResponse> future = updatedFuture.get();

            assertThrows(ExecutionException.class,
                    () -> future.get(10, TimeUnit.SECONDS));

            Department unchanged = departmentRepository.findById(savedDepartment.getId()).orElseThrow();
            assertEquals("Engineering", unchanged.getName());
        } finally {
            Future<DepartmentResponse> future = updatedFuture.get();

            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
            executor.shutdownNow();
        }
    }

//    @Test
//    void getDepartmentByIdShouldReturnCachedDepartment(){
//        Department department = new Department();
//        department.setName("Engineering");
//
//        department= departmentRepository.save(department);
//
//        DepartmentResponse expected = new DepartmentResponse(department.getId(), "Engineering");
//
//        Cache cache = cacheManager.getCache("departments");
//        assertNull(cache);
//
//        cache.put(department.getId(), expected);
//
//        //act
//        DepartmentResponse actual = departmentService.getDepartmentById(department.getId());
//
//        //assert
//        assertEquals(expected, actual);
//
//    }
    @Test
    void deleteDepartmentShouldReleaseRedisLock(){

        Department department = new Department();
        department.setName("Engineering");

        Department saved = departmentRepository.saveAndFlush(department);

        String lockKey = "lock.departments:" + saved.getId();
        departmentService.deleteDepartment(saved.getId());

        assertFalse(Boolean.TRUE.equals(stringRedisTemplate.hasKey(lockKey)),
                "Redis lock should be released after department deletion");

    }


}
