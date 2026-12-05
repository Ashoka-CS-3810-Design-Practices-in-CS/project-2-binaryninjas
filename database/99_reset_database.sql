-- Wipes everything so the next backend start re-imports the catalogue and re-seeds demo data.
DROP DATABASE IF EXISTS ashoka_library;
CREATE DATABASE ashoka_library CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
