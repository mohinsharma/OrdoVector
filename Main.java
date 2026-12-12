import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

/**
 * =====================================================================
 * Main.java
 * =====================================================================
 * Main application class containing the CLI interactive menu and
 * coordinating StudentModule, JobModule, WorkstationModule, and DatabaseModule.
 * 
 * Part of ORDO VECTOR: High-Performance GPU Cluster & Lab Workstation Job Scheduler
 */

public class Main {
    private static final Scanner scanner = new Scanner(System.in);
    private static final StudentManager studentManager = new StudentManager();
    private static final WorkstationManager workstationManager = new WorkstationManager();
    private static final JobManager jobManager = new JobManager();
    private static DatabaseManager databaseManager;

    public static void main(String[] args) {
        System.out.println("Initializing ORDO VECTOR GPU Lab Management System...");
        databaseManager = new DatabaseManager();

        // Initialize default sample data (loads from DB if connected, else seeds memory)
        initializeClusterEnvironment();

        boolean running = true;
        while (running) {
            displayMenu();
            System.out.print("Enter your choice: ");
            String choice = scanner.nextLine().trim();

            switch (choice) {
                case "1":
                    handleRegisterStudent();
                    break;
                case "2":
                    handleRegisterWorkstation();
                    break;
                case "3":
                    handleSubmitJob();
                    break;
                case "4":
                    handleViewAllJobs();
                    break;
                case "5":
                    handleViewPendingJobs();
                    break;
                case "6":
                    handleViewWorkstations();
                    break;
                case "7":
                    handleStartJobScheduler();
                    break;
                case "8":
                    handleViewJobHistory();
                    break;
                case "9":
                    System.out.println("\nExiting ORDO VECTOR. Thank you for using the GPU Lab Scheduler!");
                    running = false;
                    break;
                default:
                    System.out.println("\n[!] Invalid option. Please enter a number between 1 and 9.\n");
            }
        }
    }

    private static void displayMenu() {
        System.out.println("========== ORDO VECTOR ==========");
        System.out.println("    GPU CLUSTER JOB SCHEDULER    ");
        System.out.println("=================================");
        System.out.println("1. Register Student");
        System.out.println("2. Register Workstation");
        System.out.println("3. Submit Compute Job");
        System.out.println("4. View All Jobs");
        System.out.println("5. View Pending Jobs");
        System.out.println("6. View Workstations");
        System.out.println("7. Start Job Scheduler");
        System.out.println("8. View Job History");
        System.out.println("9. Exit");
        System.out.println("=================================");
    }

    /**
     * Seeds initial hardware and student profiles for immediate university lab simulation.
     */
    private static void initializeClusterEnvironment() {
        // If MySQL database is available, load persisted entities
        if (databaseManager != null && databaseManager.isDbAvailable()) {
            List<Student> dbStudents = databaseManager.loadStudents();
            for (Student s : dbStudents) {
                studentManager.registerStudent(s);
            }
            List<Workstation> dbNodes = databaseManager.loadWorkstations();
            for (Workstation ws : dbNodes) {
                workstationManager.registerWorkstation(ws);
            }
            List<ComputeJob> dbJobs = databaseManager.loadJobHistory();
            for (ComputeJob j : dbJobs) {
                jobManager.restoreJob(j);
            }
        }

        // If no students registered yet, populate standard university lab data
        if (studentManager.getAllStudents().isEmpty()) {
            Student s1 = new Student("S101", "Aarav Sharma", "CSE (AI Specialization)");
            Student s2 = new Student("S102", "Priya Patel", "Data Science & Engg");
            Student s3 = new Student("S103", "Rohan Verma", "Electronics & Comm");
            Student s4 = new Student("S104", "Ananya Iyer", "Robotics & Automation");

            studentManager.registerStudent(s1);
            studentManager.registerStudent(s2);
            studentManager.registerStudent(s3);
            studentManager.registerStudent(s4);

            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveStudent(s1);
                databaseManager.saveStudent(s2);
                databaseManager.saveStudent(s3);
                databaseManager.saveStudent(s4);
            }
        }

        // If no workstations registered yet, populate standard GPU workstations
        if (workstationManager.getAllWorkstations().isEmpty()) {
            Workstation w1 = new Workstation("GPU01", "Node-Alpha", "NVIDIA RTX 4090", 24);
            Workstation w2 = new Workstation("GPU02", "Node-Beta", "NVIDIA RTX A6000", 48);
            Workstation w3 = new Workstation("GPU03", "Node-Gamma", "NVIDIA RTX 3080", 10);
            Workstation w4 = new Workstation("GPU04", "Node-Delta", "NVIDIA A100 Tensor Core", 80);

            workstationManager.registerWorkstation(w1);
            workstationManager.registerWorkstation(w2);
            workstationManager.registerWorkstation(w3);
            workstationManager.registerWorkstation(w4);

            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveWorkstation(w1);
                databaseManager.saveWorkstation(w2);
                databaseManager.saveWorkstation(w3);
                databaseManager.saveWorkstation(w4);
            }
        }
    }

    // =====================================================================
    // MENU HANDLERS
    // =====================================================================

    private static void handleRegisterStudent() {
        System.out.println("\n========== ORDO VECTOR ==========");
        System.out.println("--- Register New Student ---");
        System.out.print("Enter Student ID (e.g., S105): ");
        String id = scanner.nextLine().trim();

        if (id.isEmpty()) {
            System.out.println("[!] Student ID cannot be empty.\n");
            return;
        }

        if (studentManager.isValidStudent(id)) {
            System.out.println("[!] A student with ID " + id + " already exists.\n");
            return;
        }

        System.out.print("Enter Student Name: ");
        String name = scanner.nextLine().trim();

        System.out.print("Enter Department: ");
        String dept = scanner.nextLine().trim();

        Student student = new Student(id, name, dept);
        boolean registered = studentManager.registerStudent(student);

        if (registered) {
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveStudent(student);
            }
            System.out.println("\nStudent registered successfully!");
            System.out.println("Student ID: " + student.getStudentId() + " | Name: " + student.getStudentName() + " | Dept: " + student.getDepartment());
            System.out.println("All registered students in system: " + studentManager.getRegisteredStudentIds() + "\n");
        } else {
            System.out.println("\n[!] Failed to register student (Duplicate ID or invalid data).\n");
        }
    }

    private static void handleRegisterWorkstation() {
        System.out.println("\n========== ORDO VECTOR ==========");
        System.out.println("--- Register New GPU Workstation ---");
        System.out.print("Enter Workstation ID (e.g., GPU05): ");
        String id = scanner.nextLine().trim();

        if (id.isEmpty()) {
            System.out.println("[!] Workstation ID cannot be empty.\n");
            return;
        }

        if (workstationManager.getWorkstation(id) != null) {
            System.out.println("[!] Workstation with ID " + id + " already exists.\n");
            return;
        }

        System.out.print("Enter Node Name (e.g., Node-Epsilon): ");
        String name = scanner.nextLine().trim();

        System.out.print("Enter GPU Model (e.g., NVIDIA H100): ");
        String model = scanner.nextLine().trim();

        System.out.print("Enter Total VRAM in GB (e.g., 80): ");
        int vram = 0;
        try {
            vram = Integer.parseInt(scanner.nextLine().trim());
            if (vram <= 0) {
                System.out.println("[!] Total VRAM must be a positive integer.\n");
                return;
            }
        } catch (NumberFormatException e) {
            System.out.println("[!] Invalid number format for VRAM.\n");
            return;
        }

        Workstation ws = new Workstation(id, name, model, vram);
        workstationManager.registerWorkstation(ws);

        if (databaseManager != null && databaseManager.isDbAvailable()) {
            databaseManager.saveWorkstation(ws);
        }

        System.out.println("\nWorkstation registered successfully!");
        System.out.println("Node: " + id + " | GPU: " + model + " | VRAM: " + vram + " GB\n");
    }

    private static void handleSubmitJob() {
        System.out.println("\n========== ORDO VECTOR ==========");
        System.out.println("--- Submit Compute Job ---");
        System.out.println("1. Manual Single Job Submission");
        System.out.println("2. Simulated Multi-Student Concurrent Submission (Threads Demo)");
        System.out.print("Choose mode (1 or 2): ");
        String mode = scanner.nextLine().trim();

        if ("2".equals(mode)) {
            simulateConcurrentSubmissions();
            return;
        }

        System.out.print("Enter Job ID (e.g., J101): ");
        String jobId = scanner.nextLine().trim();

        if (jobId.isEmpty()) {
            System.out.println("[!] Job ID cannot be empty.\n");
            return;
        }

        if (jobManager.getJob(jobId) != null) {
            System.out.println("[!] Job with ID " + jobId + " already exists.\n");
            return;
        }

        System.out.print("Enter Student ID: ");
        String studentId = scanner.nextLine().trim();

        // Validate Student existence (case-insensitive)
        if (!studentManager.isValidStudent(studentId)) {
            System.out.println("\n[!] Student ID '" + studentId + "' is not registered.");
            List<String> registeredIds = studentManager.getRegisteredStudentIds();
            if (registeredIds.isEmpty()) {
                System.out.println("    No students are currently registered in memory. Please choose Option 1 to register a student.\n");
            } else {
                System.out.println("    Available registered student IDs: " + registeredIds);
                System.out.println("    (Note: If you restarted the application and MySQL is offline, in-memory data resets across runs.)\n");
            }
            return;
        }

        // Use canonical registered ID
        Student registeredStudent = studentManager.getStudent(studentId);
        studentId = registeredStudent.getStudentId();
        System.out.println("[Verified Student: " + registeredStudent.getStudentName() + " (" + studentId + ")]");

        System.out.print("Enter Job Name (e.g., LLM_FineTuning): ");
        String jobName = scanner.nextLine().trim();

        System.out.println("Select Priority:");
        System.out.println("  1. FINAL_YEAR_THESIS (Highest)");
        System.out.println("  2. LAB_ASSIGNMENT    (Medium)");
        System.out.println("  3. PERSONAL_PRACTICE (Lowest)");
        System.out.print("Enter choice (1-3): ");
        String pChoice = scanner.nextLine().trim();

        JobPriority priority;
        switch (pChoice) {
            case "1":
                priority = JobPriority.FINAL_YEAR_THESIS;
                break;
            case "2":
                priority = JobPriority.LAB_ASSIGNMENT;
                break;
            case "3":
                priority = JobPriority.PERSONAL_PRACTICE;
                break;
            default:
                System.out.println("[!] Invalid choice. Defaulting to PERSONAL_PRACTICE.");
                priority = JobPriority.PERSONAL_PRACTICE;
        }

        System.out.print("Enter Required VRAM in GB (e.g., 8): ");
        int requiredVRAM;
        try {
            requiredVRAM = Integer.parseInt(scanner.nextLine().trim());
            if (requiredVRAM <= 0) {
                System.out.println("[!] Required VRAM must be positive.\n");
                return;
            }
        } catch (NumberFormatException e) {
            System.out.println("[!] Invalid number format for VRAM.\n");
            return;
        }

        System.out.print("Enter Simulated Execution Time in seconds (e.g., 3): ");
        int executionTime;
        try {
            executionTime = Integer.parseInt(scanner.nextLine().trim());
            if (executionTime <= 0) {
                System.out.println("[!] Execution time must be positive.\n");
                return;
            }
        } catch (NumberFormatException e) {
            System.out.println("[!] Invalid number format for execution time.\n");
            return;
        }

        ComputeJob job = new ComputeJob(
                jobId,
                studentId,
                jobName,
                priority,
                requiredVRAM,
                executionTime,
                System.currentTimeMillis()
        );

        boolean submitted = jobManager.submitJob(job);
        if (submitted) {
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveJob(job);
            }
            System.out.println("\nJob submitted successfully!");
            System.out.println("Job ID: " + job.getJobId());
            System.out.println("Priority: " + job.getPriority().name());
            System.out.println("Required VRAM: " + job.getRequiredVRAM() + " GB\n");
        } else {
            System.out.println("\n[!] Failed to submit job.\n");
        }
    }

    /**
     * Demonstrates multiple student submission threads concurrently submitting jobs into PriorityQueue.
     */
    private static void simulateConcurrentSubmissions() {
        System.out.println("\n--- Launching Concurrent Student Submission Threads ---");

        List<ComputeJob> batchStudent1 = Arrays.asList(
                new ComputeJob("J201", "S101", "BERT_Sentiment_Analysis", JobPriority.FINAL_YEAR_THESIS, 8, 2, System.currentTimeMillis()),
                new ComputeJob("J202", "S101", "Diffusion_Art_Gen", JobPriority.PERSONAL_PRACTICE, 6, 2, System.currentTimeMillis() + 10)
        );

        List<ComputeJob> batchStudent2 = Arrays.asList(
                new ComputeJob("J203", "S102", "ResNet50_MedicalImaging", JobPriority.FINAL_YEAR_THESIS, 16, 3, System.currentTimeMillis() + 5),
                new ComputeJob("J204", "S102", "Lab3_MNIST_Classifier", JobPriority.LAB_ASSIGNMENT, 4, 1, System.currentTimeMillis() + 15)
        );

        List<ComputeJob> batchStudent3 = Arrays.asList(
                new ComputeJob("J205", "S103", "YOLOv8_TrafficDetection", JobPriority.LAB_ASSIGNMENT, 8, 2, System.currentTimeMillis() + 8),
                new ComputeJob("J206", "S103", "Extreme_VRAM_Test_Overload", JobPriority.FINAL_YEAR_THESIS, 120, 2, System.currentTimeMillis() + 20) // tests OutOfGPUMemoryException
        );

        StudentSubmissionThread t1 = new StudentSubmissionThread("S101", batchStudent1, jobManager, databaseManager);
        StudentSubmissionThread t2 = new StudentSubmissionThread("S102", batchStudent2, jobManager, databaseManager);
        StudentSubmissionThread t3 = new StudentSubmissionThread("S103", batchStudent3, jobManager, databaseManager);

        t1.start();
        t2.start();
        t3.start();

        try {
            t1.join();
            t2.join();
            t3.join();
        } catch (InterruptedException e) {
            System.out.println("Student threads interrupted.");
        }

        System.out.println("\nAll 3 student submission threads completed concurrent submissions.");
        System.out.println("Pending jobs in PriorityQueue: " + jobManager.getPendingCount() + "\n");
    }

    private static void handleViewAllJobs() {
        jobManager.displayAllJobs();
    }

    private static void handleViewPendingJobs() {
        jobManager.displayPendingJobs();
    }

    private static void handleViewWorkstations() {
        workstationManager.displayAllWorkstations();
    }

    private static void handleStartJobScheduler() {
        System.out.print("Enter number of worker threads (e.g., 2 or 3): ");
        int workers = 2;
        try {
            String input = scanner.nextLine().trim();
            if (!input.isEmpty()) {
                workers = Integer.parseInt(input);
                if (workers <= 0) workers = 2;
            }
        } catch (NumberFormatException e) {
            workers = 2;
        }

        ClusterScheduler scheduler = new ClusterScheduler(jobManager, workstationManager, databaseManager);
        scheduler.runScheduler(workers);
    }

    private static void handleViewJobHistory() {
        System.out.println("\n-------------------------------- JOB EXECUTION HISTORY --------------------------------");
        List<ComputeJob> history;
        if (databaseManager != null && databaseManager.isDbAvailable()) {
            history = databaseManager.loadJobHistory();
            System.out.println("[Source: MySQL Database 'OrdoVector']");
        } else {
            history = jobManager.getAllJobs();
            System.out.println("[Source: Cluster In-Memory Log]");
        }

        if (history == null || history.isEmpty()) {
            System.out.println("No job history found.");
            System.out.println("---------------------------------------------------------------------------------------\n");
            return;
        }

        System.out.printf("%-8s %-10s %-24s %-18s %-8s %-12s %-10s%n",
                "Job ID", "Student", "Job Name", "Priority", "VRAM", "Status", "Node");
        System.out.println("---------------------------------------------------------------------------------------");
        for (ComputeJob j : history) {
            System.out.printf("%-8s %-10s %-24s %-18s %-8s %-12s %-10s%n",
                    j.getJobId(), j.getStudentId(), j.getJobName(),
                    j.getPriority().name(), j.getRequiredVRAM() + " GB",
                    j.getStatus().name(), j.getAssignedWorkstationId());
        }
        System.out.println("---------------------------------------------------------------------------------------\n");
    }
}
