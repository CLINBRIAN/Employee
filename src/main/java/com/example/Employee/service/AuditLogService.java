package com.example.Employee.service;

import com.example.Employee.model.AuditLog;
import com.example.Employee.repository.AuditLogRepository;
import lombok.AllArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@AllArgsConstructor
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    @Transactional(propagation = Propagation.MANDATORY) //means this method must be called inside an existing transaction
    public void logAction(String action, String entityType, Long entityId){
        //for us to get authenticated user
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        String username = authentication!=null && authentication.isAuthenticated() ?authentication.getName(): "Unknown";

        AuditLog auditLog = new AuditLog(username, action, entityType, entityId);

        auditLogRepository.save(auditLog);


    }

}
