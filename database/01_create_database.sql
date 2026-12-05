-- Run once as the MySQL root user:   mysql -u root -p < database/01_create_database.sql
-- Tables and the full Excel catalogue are created automatically by Flyway when the backend starts.
CREATE DATABASE IF NOT EXISTS ashoka_library CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'library'@'localhost' IDENTIFIED BY 'library123';
GRANT ALL PRIVILEGES ON ashoka_library.* TO 'library'@'localhost';
FLUSH PRIVILEGES;
