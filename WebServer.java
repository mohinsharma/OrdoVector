import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * =====================================================================
 * WebServer.java
 * =====================================================================
 * Built-in HTTP server (JDK com.sun.net.httpserver) serving the
 * ORDO VECTOR web frontend and REST API backed by the real Java domain
 * managers and MySQL persistence (zero mock/seeded data).
 *
 * Run:
 *   start-server.bat
 * Or manually:
 *   javac *.java
 *   java -cp ".;lib/*" WebServer
 */
public class WebServer {
    private static final int DEFAULT_PORT = 8080;
    private static final Path FRONTEND_DIR = Paths.get("frontend").toAbsolutePath().normalize();

    private static StudentManager studentManager = new StudentManager();
    private static WorkstationManager workstationManager = new WorkstationManager();
    private static JobManager jobManager = new JobManager();
    private static DatabaseManager databaseManager;

    private static final AtomicBoolean schedulerRunning = new AtomicBoolean(false);
    private static final LinkedList<String> eventLogs = new LinkedList<>();
    private static final int MAX_LOGS = 80;

    public static void main(String[] args) throws IOException {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
            }
        }

        addLog("Initializing ORDO VECTOR server (no mock data)...");
        databaseManager = new DatabaseManager();
        reloadFromDatabase();

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/state", new StateHandler());
        server.createContext("/api/db/reconnect", new DbReconnectHandler());
        server.createContext("/api/students", new StudentsHandler());
        server.createContext("/api/workstations", new WorkstationsHandler());
        server.createContext("/api/jobs/cancel", new JobsCancelHandler());
        server.createContext("/api/jobs", new JobsHandler());
        server.createContext("/api/demo/concurrent", new ConcurrentDemoHandler());
        server.createContext("/api/demo", new DemoDataHandler());
        server.createContext("/api/scheduler/start", new SchedulerStartHandler());
        server.createContext("/", new StaticFileHandler());

        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        String url = "http://localhost:" + port;
        addLog("Web dashboard listening at " + url);
        System.out.println("===================================================");
        System.out.println("  ORDO VECTOR Web Server is running!");
        System.out.println("  Open in your browser: " + url);
        System.out.println("  MySQL connected: " + (databaseManager != null && databaseManager.isDbAvailable()));
        if (databaseManager != null && !databaseManager.isDbAvailable()) {
            System.out.println("  MySQL status: " + databaseManager.getLastError());
        }
        System.out.println("  Press Ctrl+C to stop.");
        System.out.println("===================================================");
    }

    private static synchronized void reloadFromDatabase() {
        studentManager = new StudentManager();
        workstationManager = new WorkstationManager();
        jobManager = new JobManager();

        if (databaseManager != null && databaseManager.isDbAvailable()) {
            List<Student> students = databaseManager.loadStudents();
            for (Student s : students) {
                studentManager.registerStudent(s);
            }
            List<Workstation> nodes = databaseManager.loadWorkstations();
            for (Workstation ws : nodes) {
                workstationManager.registerWorkstation(ws);
            }
            List<ComputeJob> jobs = databaseManager.loadJobHistory();
            for (ComputeJob j : jobs) {
                jobManager.restoreJob(j);
            }
            addLog("Loaded from MySQL '" + DatabaseConfig.getDatabaseName() + "': "
                    + students.size() + " student(s), "
                    + nodes.size() + " workstation(s), "
                    + jobs.size() + " job(s).");
        } else {
            String err = databaseManager != null ? databaseManager.getLastError() : "Database manager not initialized.";
            addLog("MySQL disconnected: " + err);
        }
    }

    private static synchronized void addLog(String message) {
        String time = new SimpleDateFormat("HH:mm:ss").format(new Date());
        eventLogs.addFirst("[" + time + "] " + message);
        while (eventLogs.size() > MAX_LOGS) {
            eventLogs.removeLast();
        }
    }

    private static synchronized List<String> getLogsSnapshot() {
        return new ArrayList<>(eventLogs);
    }

    // =====================================================================
    // API HANDLERS
    // =====================================================================

    static class StateHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            sendJson(exchange, 200, buildStateJson());
        }
    }

    static class DbReconnectHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            if (schedulerRunning.get()) {
                sendJson(exchange, 409, errorJson("Cannot reconnect while scheduler is running."));
                return;
            }

            Map<String, String> body = parseSimpleJson(readBody(exchange));
            String host = trim(body.get("host"));
            String portStr = trim(body.get("port"));
            String dbName = trim(body.get("database"));
            String user = trim(body.get("username"));
            String pass = body.get("password");

            if (!host.isEmpty()) DatabaseConfig.setHost(host);
            if (!portStr.isEmpty()) {
                int p = parseInt(portStr, -1);
                if (p > 0 && p <= 65535) DatabaseConfig.setPort(p);
            }
            if (!dbName.isEmpty()) DatabaseConfig.setDatabaseName(dbName);
            if (!user.isEmpty()) DatabaseConfig.setUsername(user);
            if (pass != null) DatabaseConfig.setPassword(pass);

            boolean connected = databaseManager.testConnection();
            if (connected) {
                reloadFromDatabase();
                sendJson(exchange, 200, "{\"ok\":true,\"dbConnected\":true}");
            } else {
                String err = databaseManager.getLastError();
                addLog("MySQL reconnect failed: " + err);
                sendJson(exchange, 503, errorJson(err));
            }
        }
    }

    static class StudentsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            Map<String, String> body = parseSimpleJson(readBody(exchange));
            String id = trim(body.get("studentId"));
            String name = trim(body.get("studentName"));
            String dept = trim(body.get("department"));

            if (id.isEmpty() || name.isEmpty() || dept.isEmpty()) {
                sendJson(exchange, 400, errorJson("Student ID, name, and department are required."));
                return;
            }
            if (studentManager.isValidStudent(id)) {
                sendJson(exchange, 409, errorJson("A student with ID " + id.toUpperCase() + " already exists."));
                return;
            }

            Student student = new Student(id, name, dept);
            boolean ok = studentManager.registerStudent(student);
            if (!ok) {
                sendJson(exchange, 400, errorJson("Failed to register student."));
                return;
            }
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveStudent(student);
            }
            addLog("Registered student " + student.getStudentId() + " (" + student.getStudentName() + ").");
            sendJson(exchange, 201, "{\"ok\":true,\"student\":" + studentJson(student) + "}");
        }
    }

    static class WorkstationsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            Map<String, String> body = parseSimpleJson(readBody(exchange));
            String id = trim(body.get("workstationId"));
            String name = trim(body.get("workstationName"));
            String model = trim(body.get("gpuModel"));
            int totalVRAM = parseInt(body.get("totalVRAM"), -1);

            if (id.isEmpty() || name.isEmpty() || model.isEmpty() || totalVRAM <= 0) {
                sendJson(exchange, 400, errorJson("Valid workstation ID, name, GPU model, and positive VRAM are required."));
                return;
            }
            if (workstationManager.getWorkstation(id) != null) {
                sendJson(exchange, 409, errorJson("Workstation " + id + " already exists."));
                return;
            }

            Workstation ws = new Workstation(id, name, model, totalVRAM);
            workstationManager.registerWorkstation(ws);
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveWorkstation(ws);
            }
            addLog("Registered workstation " + id + " (" + model + ", " + totalVRAM + " GB VRAM).");
            sendJson(exchange, 201, "{\"ok\":true,\"workstation\":" + workstationJson(ws) + "}");
        }
    }

    static class JobsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            Map<String, String> body = parseSimpleJson(readBody(exchange));
            String jobId = trim(body.get("jobId"));
            String studentId = trim(body.get("studentId"));
            String jobName = trim(body.get("jobName"));
            String priorityStr = trim(body.get("priority"));
            int requiredVRAM = parseInt(body.get("requiredVRAM"), -1);
            int executionTime = parseInt(body.get("executionTime"), -1);

            if (jobId.isEmpty() || studentId.isEmpty() || jobName.isEmpty()) {
                sendJson(exchange, 400, errorJson("Job ID, Student ID, and Job Name are required."));
                return;
            }
            if (jobManager.getJob(jobId) != null) {
                sendJson(exchange, 409, errorJson("Job ID " + jobId + " already exists."));
                return;
            }
            if (!studentManager.isValidStudent(studentId)) {
                sendJson(exchange, 400, errorJson("Student ID '" + studentId + "' is not registered."));
                return;
            }
            if (requiredVRAM <= 0 || executionTime <= 0) {
                sendJson(exchange, 400, errorJson("Required VRAM and Execution Time must be positive integers."));
                return;
            }

            JobPriority priority;
            try {
                priority = JobPriority.valueOf(priorityStr);
            } catch (IllegalArgumentException e) {
                priority = JobPriority.PERSONAL_PRACTICE;
            }

            Student student = studentManager.getStudent(studentId);
            ComputeJob job = new ComputeJob(
                    jobId,
                    student.getStudentId(),
                    jobName,
                    priority,
                    requiredVRAM,
                    executionTime,
                    System.currentTimeMillis()
            );

            boolean ok = jobManager.submitJob(job);
            if (!ok) {
                sendJson(exchange, 400, errorJson("Failed to submit job."));
                return;
            }
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveJob(job);
            }
            addLog("Submitted job " + job.getJobId() + " ('" + job.getJobName() + "', " + job.getPriority().name() + ", " + job.getRequiredVRAM() + " GB).");
            sendJson(exchange, 201, "{\"ok\":true,\"job\":" + jobJson(job) + "}");
        }
    }

    static class JobsCancelHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            Map<String, String> body = parseSimpleJson(readBody(exchange));
            String jobId = trim(body.get("jobId"));
            boolean cancelled = jobManager.cancelJob(jobId);
            if (!cancelled) {
                sendJson(exchange, 400, errorJson("Only pending jobs can be cancelled."));
                return;
            }
            if (databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.updateJobStatus(jobId, JobStatus.CANCELLED, "UNASSIGNED");
            }
            addLog("Cancelled pending job " + jobId + ".");
            sendJson(exchange, 200, "{\"ok\":true}");
        }
    }

    static class ConcurrentDemoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }

            ensureDemoPrerequisites();

            int nextNum = 201;
            while (jobManager.getJob("J" + nextNum) != null) {
                nextNum++;
            }

            long now = System.currentTimeMillis();
            List<ComputeJob> b1 = Arrays.asList(
                    new ComputeJob("J" + nextNum, "S101", "BERT_Sentiment_Analysis", JobPriority.FINAL_YEAR_THESIS, 8, 2, now),
                    new ComputeJob("J" + (nextNum + 1), "S101", "Diffusion_Art_Gen", JobPriority.PERSONAL_PRACTICE, 6, 2, now + 10)
            );
            List<ComputeJob> b2 = Arrays.asList(
                    new ComputeJob("J" + (nextNum + 2), "S102", "ResNet50_MedicalImaging", JobPriority.FINAL_YEAR_THESIS, 16, 3, now + 5),
                    new ComputeJob("J" + (nextNum + 3), "S102", "Lab3_MNIST_Classifier", JobPriority.LAB_ASSIGNMENT, 4, 1, now + 15)
            );
            List<ComputeJob> b3 = Arrays.asList(
                    new ComputeJob("J" + (nextNum + 4), "S103", "YOLOv8_TrafficDetection", JobPriority.LAB_ASSIGNMENT, 8, 2, now + 8),
                    new ComputeJob("J" + (nextNum + 5), "S103", "Extreme_VRAM_Test_Overload", JobPriority.FINAL_YEAR_THESIS, 120, 2, now + 20),
                    new ComputeJob("J" + (nextNum + 6), "S104", "Long_Timeout_Test", JobPriority.LAB_ASSIGNMENT, 8, 10, now + 25)
            );

            StudentSubmissionThread t1 = new StudentSubmissionThread("S101", b1, jobManager, databaseManager);
            StudentSubmissionThread t2 = new StudentSubmissionThread("S102", b2, jobManager, databaseManager);
            StudentSubmissionThread t3 = new StudentSubmissionThread("S103", b3, jobManager, databaseManager);

            t1.start();
            t2.start();
            t3.start();
            try {
                t1.join();
                t2.join();
                t3.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            addLog("Concurrent threads demo submitted 7 jobs (including 120 GB OOM & 10s Timeout failure tests).");
            sendJson(exchange, 200, "{\"ok\":true,\"addedJobs\":7,\"pending\":" + jobManager.getPendingCount() + "}");
        }
    }

    private static void ensureDemoPrerequisites() {
        Student[] demoStudents = {
                new Student("S101", "Aarav Sharma", "CSE (AI Specialization)"),
                new Student("S102", "Priya Patel", "Data Science & Engg"),
                new Student("S103", "Rohan Verma", "Electronics & Comm"),
                new Student("S104", "Ananya Iyer", "Robotics & Automation")
        };
        for (Student s : demoStudents) {
            if (studentManager.registerStudent(s) && databaseManager != null && databaseManager.isDbAvailable()) {
                databaseManager.saveStudent(s);
            }
        }
        Workstation[] demoNodes = {
                new Workstation("GPU01", "Node-Alpha", "NVIDIA RTX 4090", 24),
                new Workstation("GPU02", "Node-Beta", "NVIDIA RTX A6000", 48),
                new Workstation("GPU03", "Node-Gamma", "NVIDIA RTX 3080", 10),
                new Workstation("GPU04", "Node-Delta", "NVIDIA A100 Tensor Core", 80)
        };
        for (Workstation ws : demoNodes) {
            if (workstationManager.getWorkstation(ws.getWorkstationId()) == null) {
                workstationManager.registerWorkstation(ws);
                if (databaseManager != null && databaseManager.isDbAvailable()) {
                    databaseManager.saveWorkstation(ws);
                }
            }
        }
    }

    static class DemoDataHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }

            int addedStudents = 0;
            int addedNodes = 0;
            int addedJobs = 0;

            Student[] demoStudents = {
                    new Student("S101", "Aarav Sharma", "CSE (AI Specialization)"),
                    new Student("S102", "Priya Patel", "Data Science & Engg"),
                    new Student("S103", "Rohan Verma", "Electronics & Comm"),
                    new Student("S104", "Ananya Iyer", "Robotics & Automation")
            };
            for (Student s : demoStudents) {
                if (studentManager.registerStudent(s)) {
                    addedStudents++;
                    if (databaseManager != null && databaseManager.isDbAvailable()) {
                        databaseManager.saveStudent(s);
                    }
                }
            }

            Workstation[] demoNodes = {
                    new Workstation("GPU01", "Node-Alpha", "NVIDIA RTX 4090", 24),
                    new Workstation("GPU02", "Node-Beta", "NVIDIA RTX A6000", 48),
                    new Workstation("GPU03", "Node-Gamma", "NVIDIA RTX 3080", 10),
                    new Workstation("GPU04", "Node-Delta", "NVIDIA A100 Tensor Core", 80)
            };
            for (Workstation ws : demoNodes) {
                if (workstationManager.getWorkstation(ws.getWorkstationId()) == null) {
                    workstationManager.registerWorkstation(ws);
                    addedNodes++;
                    if (databaseManager != null && databaseManager.isDbAvailable()) {
                        databaseManager.saveWorkstation(ws);
                    }
                }
            }

            int nextNum = 101;
            while (jobManager.getJob("J" + nextNum) != null) {
                nextNum++;
            }

            long now = System.currentTimeMillis();
            ComputeJob[] demoJobs = {
                    new ComputeJob("J" + nextNum, "S101", "LLM_FineTuning_Llama3", JobPriority.FINAL_YEAR_THESIS, 16, 3, now),
                    new ComputeJob("J" + (nextNum + 1), "S102", "ResNet50_MedicalImaging", JobPriority.FINAL_YEAR_THESIS, 24, 4, now + 10),
                    new ComputeJob("J" + (nextNum + 2), "S103", "YOLOv8_TrafficDetection", JobPriority.LAB_ASSIGNMENT, 8, 2, now + 20),
                    new ComputeJob("J" + (nextNum + 3), "S104", "VisionTransformer_CIFAR", JobPriority.LAB_ASSIGNMENT, 12, 3, now + 30),
                    new ComputeJob("J" + (nextNum + 4), "S101", "Diffusion_Art_Gen", JobPriority.PERSONAL_PRACTICE, 6, 2, now + 40)
            };
            for (ComputeJob job : demoJobs) {
                if (jobManager.submitJob(job)) {
                    addedJobs++;
                    if (databaseManager != null && databaseManager.isDbAvailable()) {
                        databaseManager.saveJob(job);
                    }
                }
            }

            addLog("Loaded demo data: +" + addedStudents + " student(s), +" + addedNodes + " workstation(s), +" + addedJobs + " job(s).");
            sendJson(exchange, 200, "{\"ok\":true,\"addedStudents\":" + addedStudents
                    + ",\"addedWorkstations\":" + addedNodes
                    + ",\"addedJobs\":" + addedJobs + "}");
        }
    }

    static class SchedulerStartHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendCorsEmpty(exchange);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, errorJson("Method not allowed"));
                return;
            }
            if (schedulerRunning.get()) {
                sendJson(exchange, 409, errorJson("Scheduler is already running."));
                return;
            }
            if (workstationManager.getAllWorkstations().isEmpty()) {
                sendJson(exchange, 400, errorJson("No GPU workstations registered. Register a workstation first."));
                return;
            }
            if (jobManager.getPendingCount() == 0) {
                sendJson(exchange, 400, errorJson("No pending jobs to execute. Submit jobs first."));
                return;
            }

            Map<String, String> body = parseSimpleJson(readBody(exchange));
            int workers = parseInt(body.get("workers"), 2);
            if (workers < 1) workers = 1;
            if (workers > 8) workers = 8;

            final int workerCount = workers;
            schedulerRunning.set(true);
            int pendingAtStart = jobManager.getPendingCount();
            addLog("Scheduler started with " + workerCount + " worker thread(s) for " + pendingAtStart + " pending job(s).");

            final JobManager jm = jobManager;
            final WorkstationManager wm = workstationManager;
            final DatabaseManager dm = databaseManager;

            Thread runner = new Thread(() -> {
                try {
                    ClusterScheduler scheduler = new ClusterScheduler(jm, wm, dm);
                    scheduler.runScheduler(workerCount);
                    addLog("Scheduler finished — Completed: " + jm.getCompletedCount()
                            + ", Failed: " + jm.getFailedCount()
                            + ", Pending: " + jm.getPendingCount() + ".");
                } finally {
                    schedulerRunning.set(false);
                }
            }, "WebSchedulerCoordinator");
            runner.start();

            sendJson(exchange, 202, "{\"ok\":true,\"workers\":" + workerCount + "}");
        }
    }

    // =====================================================================
    // STATIC FILE HANDLER
    // =====================================================================

    static class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path == null || path.equals("/")) {
                path = "/index.html";
            }

            Path resolved = FRONTEND_DIR.resolve(path.substring(1)).normalize();
            if (!resolved.startsWith(FRONTEND_DIR) || !Files.exists(resolved) || Files.isDirectory(resolved)) {
                byte[] msg = "404 Not Found".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
                exchange.sendResponseHeaders(404, msg.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(msg);
                }
                return;
            }

            byte[] content = Files.readAllBytes(resolved);
            exchange.getResponseHeaders().set("Content-Type", guessContentType(resolved.toString()));
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(content);
            }
        }

        private String guessContentType(String filename) {
            String lower = filename.toLowerCase();
            if (lower.endsWith(".html")) return "text/html; charset=utf-8";
            if (lower.endsWith(".css")) return "text/css; charset=utf-8";
            if (lower.endsWith(".js")) return "application/javascript; charset=utf-8";
            if (lower.endsWith(".svg")) return "image/svg+xml";
            if (lower.endsWith(".json")) return "application/json; charset=utf-8";
            return "application/octet-stream";
        }
    }

    // =====================================================================
    // JSON SERIALIZATION & HELPERS
    // =====================================================================

    private static String buildStateJson() {
        Collection<Workstation> nodes = workstationManager.getAllWorkstations();
        List<Student> students = studentManager.getAllStudents();
        List<ComputeJob> allJobs = jobManager.getAllJobs();
        List<ComputeJob> pendingJobs = jobManager.getPendingJobs();

        int totalVRAM = 0;
        int availVRAM = 0;
        for (Workstation ws : nodes) {
            totalVRAM += ws.getTotalVRAM();
            availVRAM += ws.getAvailableVRAM();
        }
        int runningCount = 0;
        for (ComputeJob j : allJobs) {
            if (j.getStatus() == JobStatus.RUNNING) runningCount++;
        }

        boolean connected = databaseManager != null && databaseManager.isDbAvailable();
        String dbError = databaseManager != null ? databaseManager.getLastError() : "";

        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"dbConnected\":").append(connected).append(",");
        sb.append("\"dbError\":\"").append(esc(dbError)).append("\",");
        sb.append("\"dbConfig\":{")
                .append("\"host\":\"").append(esc(DatabaseConfig.getHost())).append("\",")
                .append("\"port\":").append(DatabaseConfig.getPort()).append(",")
                .append("\"database\":\"").append(esc(DatabaseConfig.getDatabaseName())).append("\",")
                .append("\"username\":\"").append(esc(DatabaseConfig.getUsername())).append("\"")
                .append("},");
        sb.append("\"schedulerRunning\":").append(schedulerRunning.get()).append(",");
        sb.append("\"summary\":{")
                .append("\"totalVRAM\":").append(totalVRAM).append(",")
                .append("\"usedVRAM\":").append(totalVRAM - availVRAM).append(",")
                .append("\"availableVRAM\":").append(availVRAM).append(",")
                .append("\"pending\":").append(pendingJobs.size()).append(",")
                .append("\"running\":").append(runningCount).append(",")
                .append("\"completed\":").append(jobManager.getCompletedCount()).append(",")
                .append("\"failed\":").append(jobManager.getFailedCount()).append(",")
                .append("\"totalJobs\":").append(allJobs.size()).append(",")
                .append("\"students\":").append(students.size()).append(",")
                .append("\"workstations\":").append(nodes.size())
                .append("},");

        sb.append("\"students\":[");
        for (int i = 0; i < students.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(studentJson(students.get(i)));
        }
        sb.append("],");

        sb.append("\"workstations\":[");
        int wIdx = 0;
        for (Workstation ws : nodes) {
            if (wIdx++ > 0) sb.append(",");
            sb.append(workstationJson(ws));
        }
        sb.append("],");

        sb.append("\"pendingJobs\":[");
        for (int i = 0; i < pendingJobs.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(jobJson(pendingJobs.get(i)));
        }
        sb.append("],");

        sb.append("\"jobs\":[");
        for (int i = 0; i < allJobs.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(jobJson(allJobs.get(i)));
        }
        sb.append("],");

        List<String> logs = getLogsSnapshot();
        sb.append("\"logs\":[");
        for (int i = 0; i < logs.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(esc(logs.get(i))).append("\"");
        }
        sb.append("]");
        sb.append("}");
        return sb.toString();
    }

    private static String studentJson(Student s) {
        return "{\"studentId\":\"" + esc(s.getStudentId()) + "\","
                + "\"studentName\":\"" + esc(s.getStudentName()) + "\","
                + "\"department\":\"" + esc(s.getDepartment()) + "\"}";
    }

    private static String workstationJson(Workstation ws) {
        int used = ws.getTotalVRAM() - ws.getAvailableVRAM();
        return "{\"workstationId\":\"" + esc(ws.getWorkstationId()) + "\","
                + "\"workstationName\":\"" + esc(ws.getWorkstationName()) + "\","
                + "\"gpuModel\":\"" + esc(ws.getGpuModel()) + "\","
                + "\"totalVRAM\":" + ws.getTotalVRAM() + ","
                + "\"availableVRAM\":" + ws.getAvailableVRAM() + ","
                + "\"usedVRAM\":" + used + ","
                + "\"status\":\"" + esc(ws.getStatus()) + "\"}";
    }

    private static String jobJson(ComputeJob j) {
        return "{\"jobId\":\"" + esc(j.getJobId()) + "\","
                + "\"studentId\":\"" + esc(j.getStudentId()) + "\","
                + "\"jobName\":\"" + esc(j.getJobName()) + "\","
                + "\"priority\":\"" + esc(j.getPriority().name()) + "\","
                + "\"priorityRank\":" + j.getPriority().getRank() + ","
                + "\"requiredVRAM\":" + j.getRequiredVRAM() + ","
                + "\"executionTime\":" + j.getExecutionTime() + ","
                + "\"submissionTime\":\"" + esc(j.getFormattedSubmissionTime()) + "\","
                + "\"status\":\"" + esc(j.getStatus().name()) + "\","
                + "\"assignedWorkstationId\":\"" + esc(j.getAssignedWorkstationId()) + "\"}";
    }

    private static String errorJson(String message) {
        return "{\"ok\":false,\"error\":\"" + esc(message) + "\"}";
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = is.read(buf)) != -1) {
                out.write(buf, 0, len);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static Map<String, String> parseSimpleJson(String json) {
        Map<String, String> map = new HashMap<>();
        if (json == null) return map;
        Pattern p = Pattern.compile("\"([^\"]+)\"\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|(-?\\d+)|true|false|null)");
        Matcher m = p.matcher(json);
        while (m.find()) {
            String key = m.group(1);
            String val = m.group(2) != null ? m.group(2).replace("\\\"", "\"").replace("\\\\", "\\")
                    : (m.group(3) != null ? m.group(3) : "");
            map.put(key, val);
        }
        return map;
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static int parseInt(String s, int fallback) {
        if (s == null || s.trim().isEmpty()) return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static void sendCorsEmpty(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        exchange.sendResponseHeaders(204, -1);
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
