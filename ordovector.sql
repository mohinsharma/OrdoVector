-- =====================================================================
-- ORDO VECTOR: High-Performance GPU Cluster & Lab Workstation Job Scheduler
-- Database Schema and Sample Data
-- =====================================================================

-- Step 1: Create Database
CREATE DATABASE IF NOT EXISTS OrdoVector;
USE OrdoVector;

-- Step 2: Drop existing tables to ensure clean initialization
DROP TABLE IF EXISTS compute_jobs;
DROP TABLE IF EXISTS workstations;
DROP TABLE IF EXISTS students;

-- Step 3: Create Students Table
-- Stores student information for access to GPU cluster
CREATE TABLE students (
    student_id VARCHAR(20) PRIMARY KEY,
    student_name VARCHAR(100) NOT NULL,
    department VARCHAR(100) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Step 4: Create Workstations Table
-- Stores GPU lab workstations and their hardware specifications
CREATE TABLE workstations (
    workstation_id VARCHAR(20) PRIMARY KEY,
    workstation_name VARCHAR(100) NOT NULL,
    gpu_model VARCHAR(100) NOT NULL,
    total_vram INT NOT NULL,
    available_vram INT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'IDLE'
);

-- Step 5: Create Compute Jobs Table
-- Stores compute jobs submitted by students, tracking priority and execution status
CREATE TABLE compute_jobs (
    job_id VARCHAR(20) PRIMARY KEY,
    student_id VARCHAR(20) NOT NULL,
    job_name VARCHAR(100) NOT NULL,
    priority VARCHAR(30) NOT NULL,
    required_vram INT NOT NULL,
    execution_time INT NOT NULL,
    submission_time BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    assigned_workstation VARCHAR(20) DEFAULT NULL,
    FOREIGN KEY (student_id) REFERENCES students(student_id) ON DELETE CASCADE,
    FOREIGN KEY (assigned_workstation) REFERENCES workstations(workstation_id) ON DELETE SET NULL
);

-- =====================================================================
-- Sample Records
-- =====================================================================

-- Insert Sample Students
INSERT INTO students (student_id, student_name, department) VALUES
('S101', 'Aarav Sharma', 'Computer Science & Engineering'),
('S102', 'Priya Patel', 'Artificial Intelligence & Data Science'),
('S103', 'Rohan Verma', 'Electronics & Communication'),
('S104', 'Ananya Iyer', 'Robotics & Automation');

-- Insert Sample Workstations (NVIDIA RTX and A-series GPUs)
INSERT INTO workstations (workstation_id, workstation_name, gpu_model, total_vram, available_vram, status) VALUES
('WS-01', 'Node-Alpha', 'NVIDIA RTX 4090 (24GB)', 24, 24, 'IDLE'),
('WS-02', 'Node-Beta', 'NVIDIA RTX A6000 (48GB)', 48, 48, 'IDLE'),
('WS-03', 'Node-Gamma', 'NVIDIA RTX 3080 (10GB)', 10, 10, 'IDLE'),
('WS-04', 'Node-Delta', 'NVIDIA A100 Tensor Core (80GB)', 80, 80, 'IDLE');

-- Insert Sample Compute Jobs
INSERT INTO compute_jobs (job_id, student_id, job_name, priority, required_vram, execution_time, submission_time, status, assigned_workstation) VALUES
('J101', 'S101', 'LLM_FineTuning_Llama3', 'FINAL_YEAR_THESIS', 16, 3, 1700000000000, 'COMPLETED', 'WS-01'),
('J102', 'S102', 'VisionTransformer_CIFAR', 'LAB_ASSIGNMENT', 8, 2, 1700000001000, 'COMPLETED', 'WS-03'),
('J103', 'S103', 'StableDiffusion_Draft', 'PERSONAL_PRACTICE', 6, 2, 1700000002000, 'PENDING', NULL);
