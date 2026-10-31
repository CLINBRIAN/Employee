SET @index_exists = (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'employee'
      AND index_name = 'idx_employee_salary_department'
);

SET @index_sql = IF(
    @index_exists = 0,
    'CREATE INDEX idx_employee_salary_department ON employee (salary, department_id)',
    'SELECT 1'
);

PREPARE index_statement FROM @index_sql;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;