
CREATE TABLE department (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(255) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE employee (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(255) DEFAULT NULL,
    name VARCHAR(255) DEFAULT NULL,
    salary DOUBLE NOT NULL,
    department_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    PRIMARY KEY (id),
    KEY FKbejtwvg9bxus2mffsm3swj3u9 (department_id),
    KEY idx_employee_salary_department (salary, department_id),
    CONSTRAINT FKbejtwvg9bxus2mffsm3swj3u9
        FOREIGN KEY (department_id) REFERENCES department (id)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE users (
    id BIGINT NOT NULL AUTO_INCREMENT,
    password VARCHAR(255) NOT NULL,
    role ENUM('SUPER_ADMIN','ADMIN','USER') NOT NULL,
    employee_id BIGINT NOT NULL,
    username VARCHAR(255) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY UKd1s31g1a7ilra77m65xmka3ei (employee_id),
    UNIQUE KEY UKr43af9ap4edm43mmtq01oddj6 (username),
    CONSTRAINT FKfndbe67uw6silwqnlyudtwqmo
        FOREIGN KEY (employee_id) REFERENCES employee (id)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci;
