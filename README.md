# ORDO VECTOR
## High-Performance GPU Cluster & Lab Workstation Job Scheduler

An academic Core Java console application simulating a university GPU lab where multiple students submit deep learning / computing jobs, and available GPU workstations execute those jobs based on priority and available VRAM.

---

## 1. Project Overview & Architecture

University GPU clusters are expensive, shared resources. Without intelligent scheduling, students face resource starvation, conflicting allocations, and out-of-memory crashes.

**ORDO VECTOR** solves this through:
- **Priority-Based Scheduling:** Honors final year theses over routine lab exercises and personal practice.
- **Smart Resource Allocation:** Matches job VRAM requirements against available workstation GPU memory.
- **Thread-Safe Concurrency:** Multiple worker threads process jobs concurrently without race conditions or memory over-allocation.
- **Resilient Persistence:** Connects to MySQL via JDBC (`PreparedStatement`, try-with-resources) while maintaining an in-memory fallback.

---

## 2. File Structure

All source files reside in a single directory to simplify compilation and execution:

```
OrdoVector/
│
├── Main.java               # Public entry point, CLI interactive menu, user input handling
├── StudentModule.java       # Student POJO, StudentManager, student registration & validation
├── JobModule.java           # ComputeJob, JobPriority, JobStatus, JobComparator, PriorityQueue manager, exceptions
├── WorkstationModule.java   # Workstation, WorkstationManager (HashMap), WorkerThread, StudentSubmissionThread, Scheduler
├── DatabaseModule.java      # JDBC connection, DatabaseConfig, PreparedStatement queries, schema synchronization
├── ordovector.sql           # MySQL DDL and DML sample records
└── README.md                # Comprehensive documentation, compilation guide, and viva Q&A
```

---

## 3. Technology Stack

- **Language:** Core Java (JDK 17+)
- **Collections Framework:** 
  - `PriorityQueue<ComputeJob>` with custom `JobComparator`
  - `HashMap<String, Workstation>` for $O(1)$ hardware lookups
  - `LinkedHashMap` and `ArrayList` for ordered tracking
- **Multithreading:**
  - `WorkerThread`: Concurrent worker agents polling jobs and dispatching to GPUs
  - `StudentSubmissionThread`: Concurrent student agents submitting jobs simultaneously
- **Synchronization:**
  - `synchronized (assignedNode)` on workstation instances
  - `synchronized` methods on queues and hardware managers
  - `wait()` / `notifyAll()` coordination for hardware releases
- **Exception Handling:**
  - `OutOfGPUMemoryException` (checked custom exception)
  - `JobTimeoutException` (checked custom exception)
- **Database & Persistence:**
  - MySQL 8.x
  - JDBC API (`Connection`, `PreparedStatement`, `Statement`, `ResultSet`)
  - Auto-fallback to memory mode if MySQL service is offline

---

## 4. Setup & Execution Guide

### Prerequisites
- JDK 17 or newer installed.
- VS Code or any standard terminal.
- (Optional) MySQL Server 8.x with `mysql-connector-j.jar`.

### Step 1: Clone / Open Directory
Open the VS Code integrated terminal and navigate to the `OrdoVector` folder:
```powershell
cd c:\Users\mohin\Desktop\java2\OrdoVector
```

### Step 2: (Optional) MySQL Setup
If you have MySQL running locally:
1. Open MySQL CLI or MySQL Workbench:
   ```powershell
   mysql -u root -p < ordovector.sql
   ```
2. Check database credentials inside `DatabaseModule.java`:
   - Default host: `localhost`
   - Default port: `3306`
   - Default database: `OrdoVector`
   - Default user: `root`
   - Default password: `password`

*(Note: If MySQL is not running, ORDO VECTOR will detect this and automatically run in in-memory mode, so you can evaluate the entire project without any setup errors.)*

### Step 3: Compilation
Compile all Java files in the directory:
```powershell
javac *.java
```

### Step 4: Execution
Run the application:
```powershell
java Main
```

*(If using MySQL with a connector jar):*
```powershell
java -cp ".;mysql-connector-j-8.x.jar" Main
```

---

## 5. Terminal Menu Options

```
========== ORDO VECTOR ==========
    GPU CLUSTER JOB SCHEDULER    
=================================
1. Register Student
2. Register Workstation
3. Submit Compute Job
4. View All Jobs
5. View Pending Jobs
6. View Workstations
7. Start Job Scheduler
8. View Job History
9. Exit
=================================
Enter your choice:
```

### Feature Walkthrough:
1. **Register Student:** Adds a student with ID, Name, and Department. Validates duplicate IDs.
2. **Register Workstation:** Adds a GPU node with ID, Model, and Total VRAM (e.g., 24GB, 48GB, 80GB).
3. **Submit Compute Job:** 
   - Option 1: Manual submission with priority selection (Thesis / Assignment / Practice).
   - Option 2: **Simulated Concurrent Multi-Student Submission** to demonstrate concurrent background threads submitting jobs into the `PriorityQueue`.
4. **View All Jobs:** Displays status of all submitted jobs in the cluster.
5. **View Pending Jobs:** Displays jobs currently queued in the `PriorityQueue`, ordered by the custom `JobComparator`.
6. **View Workstations:** Displays current live hardware state, including total vs. remaining VRAM.
7. **Start Job Scheduler:** Launches worker threads (e.g., 2 or 3 threads) to concurrently poll and execute pending jobs on suitable workstations with simulated compute latency (`Thread.sleep`).
8. **View Job History:** Reads completed and failed job records from MySQL or memory log.
9. **Exit:** Clean shutdown of the system.

---

## 6. Detailed Module & Code Explanations

### File 1: `StudentModule.java`
- **`Student`:** Model class (POJO) with `studentId`, `studentName`, and `department`. Includes constructors, getters, setters, and formatted string representation.
- **`StudentManager`:** Thread-safe manager using a `LinkedHashMap<String, Student>`. Provides `registerStudent()`, `getStudent()`, `isValidStudent()`, and `displayAllStudents()`.

### File 2: `JobModule.java`
- **`JobPriority`:** Enum with 3 tiers:
  1. `FINAL_YEAR_THESIS` (Rank 1 - Highest)
  2. `LAB_ASSIGNMENT` (Rank 2 - Medium)
  3. `PERSONAL_PRACTICE` (Rank 3 - Lowest)
- **`JobStatus`:** Lifecycle states: `PENDING`, `RUNNING`, `COMPLETED`, `FAILED`, `CANCELLED`.
- **`ComputeJob`:** Contains job metadata (`jobId`, `studentId`, `jobName`, `priority`, `requiredVRAM`, `executionTime`, `submissionTime`, `status`, `assignedWorkstationId`).
- **`JobComparator`:** Implements `Comparator<ComputeJob>`.
  - Compares priority ranks: lower numerical rank = higher priority.
  - If equal, compares `requiredVRAM` (lower VRAM first for efficient bin-packing).
  - If equal, compares `submissionTime` (earlier submission first / FIFO).
- **`OutOfGPUMemoryException`:** Custom checked exception thrown when requested VRAM exceeds workstation limits or cluster capacity.
- **`JobTimeoutException`:** Custom checked exception thrown when execution exceeds maximum allowed timeout.
- **`JobManager`:** Encapsulates `PriorityQueue<ComputeJob>` and a lookup map. Provides synchronized methods: `submitJob()`, `pollNextJob()`, `reQueueJob()`, `cancelJob()`, and summary metrics.

### File 3: `WorkstationModule.java`
- **`Workstation`:** Represents a physical GPU node. Maintains `totalVRAM`, `availableVRAM`, and `status`.
  - `allocateVRAM(int vram)`: Synchronized method that deducts VRAM. Throws `OutOfGPUMemoryException` if requested VRAM exceeds available VRAM.
  - `releaseVRAM(int vram)`: Synchronized method that restores VRAM. Ensures available VRAM never exceeds `totalVRAM`.
- **`WorkstationManager`:** Uses `HashMap<String, Workstation>` for $O(1)$ hardware node retrieval. Provides `findSuitableWorkstation()` and `getMaxClusterVRAM()`.
- **`WorkerThread`:** Worker thread that continuously polls pending jobs from the `JobManager` and finds a matching workstation. Uses `synchronized (assignedNode)` to guarantee race-free allocation and release. Uses `Thread.sleep()` to simulate compute workload.
- **`StudentSubmissionThread`:** Simulates student clients concurrently submitting batches of jobs.
- **`ClusterScheduler`:** Coordinates starting worker threads, joining their completion, and printing the summary table.

### File 4: `DatabaseModule.java`
- **`DatabaseConfig`:** Centralized settings for MySQL URL, user, and password.
- **`DatabaseManager`:** Manages all JDBC operations with `PreparedStatement` and `try-with-resources`. Automatically falls back to in-memory mode if MySQL is not available.

### File 5: `ordovector.sql`
- Contains schema definitions for `students`, `workstations`, and `compute_jobs` with foreign keys, constraints, and sample data.

---

## 7. 20 University Viva Questions and Answers

### Q1: What is the primary purpose of ORDO VECTOR?
**Answer:** It simulates a university GPU cluster where student jobs are prioritized, scheduled, and allocated to GPU workstations based on available VRAM and priority tiers, preventing GPU over-allocation and resource contention.

### Q2: Why did you use `PriorityQueue` for pending jobs?
**Answer:** In a GPU lab, jobs should not be strictly first-come-first-serve. Critical final year thesis projects must execute before routine lab assignments or personal practice. `PriorityQueue` guarantees that the highest-priority job is always at the head of the queue in $O(\log n)$ time.

### Q3: How does your custom `JobComparator` work?
**Answer:** It applies a 3-tier comparison:
1. **Priority Rank:** `FINAL_YEAR_THESIS` (1) < `LAB_ASSIGNMENT` (2) < `PERSONAL_PRACTICE` (3).
2. **VRAM Requirement:** For equal priority, jobs needing smaller VRAM are scheduled first to maximize GPU utilization.
3. **Submission Timestamp:** For identical priority and VRAM, the job submitted earlier runs first (FIFO fairness).

### Q4: Why did you use `HashMap<String, Workstation>`?
**Answer:** Workstations have unique identifiers (e.g., `GPU01`, `GPU02`). `HashMap` provides $O(1)$ average time complexity for instant hardware node lookup, registration, and status checking.

### Q5: How do multiple threads access the `PriorityQueue` safely?
**Answer:** `PriorityQueue` is not thread-safe by default. In `JobManager`, all queue operations (`submitJob`, `pollNextJob`, `reQueueJob`) are guarded inside `synchronized` methods/blocks, preventing race conditions.

### Q6: What happens if two worker threads try to allocate the same GPU simultaneously?
**Answer:** Each allocation and release operation synchronizes strictly on the target `Workstation` object (`synchronized (assignedNode)`). Only one worker can enter the critical section to check and deduct VRAM at any given time.

### Q7: What are the two custom exceptions and when are they thrown?
**Answer:**
1. `OutOfGPUMemoryException`: Thrown when a job requires more VRAM than a workstation or the entire cluster has available.
2. `JobTimeoutException`: Thrown when a compute job exceeds its allowed execution time threshold.

### Q8: Why are custom exceptions preferred over standard exceptions in domain logic?
**Answer:** Custom exceptions provide clear domain-specific meaning, allow tailored error messages, and enable targeted `catch` blocks without intercepting unrelated system exceptions.

### Q9: How does the scheduler handle a job that cannot fit on any workstation right now?
**Answer:** If the job can never fit (VRAM > max cluster node capacity), it throws `OutOfGPUMemoryException` and marks the job `FAILED`. If workstations are just temporarily busy, the worker re-queues the job (`jobManager.reQueueJob(job)`) and backs off briefly, allowing running jobs to complete and release memory.

### Q10: How do you prevent GPU memory from exceeding total capacity upon release?
**Answer:** In `Workstation.releaseVRAM(int vram)`, we use `Math.min(this.totalVRAM, this.availableVRAM + vram)`. This guarantees available memory never exceeds physical capacity.

### Q11: What is the purpose of `Thread.sleep()` in this project?
**Answer:** It simulates the real-world execution duration of deep learning training or scientific computation on a GPU node without locking the CPU.

### Q12: Why use `PreparedStatement` instead of regular `Statement` in JDBC?
**Answer:**
1. **Security:** Pre-compilation prevents SQL injection attacks.
2. **Performance:** The database compiles query plans once and reuses them for multiple executions.
3. **Type Safety:** Handles proper data type conversions automatically via `setString`, `setInt`, etc.

### Q13: What is the benefit of `try-with-resources`?
**Answer:** Introduced in Java 7, `try-with-resources` automatically closes any resource implementing `AutoCloseable` (such as `Connection`, `PreparedStatement`, `ResultSet`) when the block exits, preventing database connection leaks even if an exception occurs.

### Q14: How does the application handle the database if MySQL is not running?
**Answer:** `DatabaseManager` tests the connection upon startup. If a `ClassNotFoundException` or `SQLException` occurs, it prints an informative notice and switches to in-memory mode, ensuring the console application continues to function without crashing.

### Q15: What is the relationship between the `students` SQL table and the `Student` Java class?
**Answer:** It represents Object-Relational Mapping (ORM):
- `student_id` $\leftrightarrow$ `String studentId`
- `student_name` $\leftrightarrow$ `String studentName`
- `department` $\leftrightarrow$ `String department`

### Q16: What is a package-private class and why was it used here?
**Answer:** A class declared without `public`, `protected`, or `private` is package-private (accessible only within the same package/directory). Java permits only one `public` class per `.java` file matching the file name; package-private classes allow grouping closely related classes into clean module files.

### Q17: What does `volatile` keyword do in `WorkerThread`?
**Answer:** The `volatile boolean running` flag ensures that changes made to the flag by one thread are immediately visible to all other threads by bypassing thread CPU caches and reading directly from main memory.

### Q18: What is the difference between `start()` and `run()` in Java Thread?
**Answer:** Calling `run()` merely executes the method synchronously in the current caller thread. Calling `start()` requests the JVM and OS to spawn a new native thread of execution, which then calls `run()` asynchronously.

### Q19: How did you implement concurrent student submissions?
**Answer:** Through `StudentSubmissionThread`, where multiple student threads run in parallel, each submitting a list of jobs to the shared `JobManager`. This proves that our queueing mechanism handles concurrent producers and consumers.

### Q20: What is the time complexity of retrieving the next job to execute?
**Answer:** Polling the head element from a `PriorityQueue` takes $O(\log n)$ time where $n$ is the number of pending jobs, while finding the workstation using `HashMap` takes $O(1)$ amortized time.
