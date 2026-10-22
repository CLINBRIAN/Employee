package com.example.Employee.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "audit_log")
@Getter
@Setter
@AllArgsConstructor
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String username;

    @Column(nullable = false)
    private String action;

    @Column(name = "entity_type", nullable = false)
    private String entityType;

    @Column(name = "entity_id", nullable = false)
    private Long entityId;

    @Column(nullable = false, updatable = false)
    private LocalDateTime timestamp;

    public AuditLog(String username, String action,String entityType ,Long entityId ) {
        this.action = action;
        this.entityId = entityId;
        this.entityType = entityType;
        this.username = username;
        this.timestamp = LocalDateTime.now();
    }
}
