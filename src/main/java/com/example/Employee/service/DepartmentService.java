package com.example.Employee.service;

import com.example.Employee.dto.DepartmentRequest;
import com.example.Employee.dto.DepartmentResponse;

import com.example.Employee.exception.DepartmentHasEmployeesException;
import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.repository.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DepartmentService {
    private final DepartmentRepository departmentRepository;

    @Transactional
    public DepartmentResponse createDepartment( DepartmentRequest departmentRequest){
        Department department = new Department();
        department.setName(departmentRequest.getName());

        departmentRepository.save(department);

        return new DepartmentResponse(
                department.getId(),
                department.getName()
        );
    }
    @Transactional
    public DepartmentResponse getDepartmentById(Long id){
        Department department = departmentRepository.findById(id).orElseThrow(()->
                new DepartmentNotFoundException("department not found"));

        return new DepartmentResponse(
                department.getId(),
                department.getName()
        );
    }

    @Transactional(readOnly = true)
    public List<DepartmentResponse> getAllDepartments(){
        List<Department> departments = departmentRepository.findAll();

        return departments.stream()
                .map(department -> new DepartmentResponse(
                        department.getId(),
                        department.getName()
                )).toList();
    }

    @Transactional
    public DepartmentResponse updateDepartment(Long id, DepartmentRequest request){
        Department department = departmentRepository.findById(id).orElseThrow(()->
                new DepartmentNotFoundException("department not found"));

        department.setName(request.getName()); //saved through dirty checking

        return new DepartmentResponse(
                department.getId(),
                department.getName()
        );

    }
    @Transactional
    public void deleteDepartment(Long id){
        Department department = departmentRepository.findById(id).orElseThrow(()->
                new DepartmentNotFoundException("department not found"));

        if (!department.getEmployees().isEmpty()){
            throw new DepartmentHasEmployeesException("Cannot delete department because it has employees");
        }
       departmentRepository.delete(department);
    }

}
