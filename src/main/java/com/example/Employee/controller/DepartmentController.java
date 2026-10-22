package com.example.Employee.controller;

import com.example.Employee.dto.DepartmentRequest;
import com.example.Employee.dto.DepartmentResponse;
import com.example.Employee.service.DepartmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

        import java.util.List;

@RestController
@RequestMapping("/department")
@RequiredArgsConstructor
public class DepartmentController {
    private final DepartmentService departmentService;

    @PostMapping
    public ResponseEntity<DepartmentResponse> createDepartment(@Valid @RequestBody DepartmentRequest request){
        DepartmentResponse response =  departmentService.createDepartment(request);
        return ResponseEntity.status(201).body(response);
    }
    @GetMapping("/{id}")
    public ResponseEntity<DepartmentResponse> getDepartmentById(@PathVariable Long id){
        DepartmentResponse response=  departmentService.getDepartmentById(id);

        return  ResponseEntity.ok(response);
    }

    @GetMapping
    public ResponseEntity<List<DepartmentResponse>> getAllDepartments(){
        List<DepartmentResponse> departments  = departmentService.getAllDepartments();

        return ResponseEntity.ok(departments);
    }
    @PutMapping("/{id}")
    public ResponseEntity<DepartmentResponse> updateDepartment(@Valid @PathVariable Long id,
                                                               @RequestBody DepartmentRequest request){
        DepartmentResponse response =  departmentService.updateDepartment(id, request);

        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDepartment(@PathVariable Long id){
        departmentService.deleteDepartment(id);

        return ResponseEntity.noContent().build();
    }

}
