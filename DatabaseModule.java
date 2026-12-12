import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * =====================================================================
 * DatabaseModule.java
 * =====================================================================
 * Contains:
 * - DatabaseConfig class (Configurable credentials and JDBC URL)
 * - DatabaseManager class (JDBC operations with PreparedStatement & try-with-resources)
 *   * Student DB operations (insert, retrieve)
 *   * Workstation DB operations (insert, retrieve, update VRAM)
 *   * Job DB operations (insert, update status, retrieve history)
 *   * Graceful fallback mode if local MySQL service is inactive
 * 
 * Part of ORDO VECTOR: GPU Cluster & Lab Workstation Job Scheduler
 */

class DatabaseConfig {
    // Configurable database credentials (overridable via ORDO_DB_* env vars or setters)
    private static String host = envOrDefault("ORDO_DB_HOST", "localhost");
    private static int port = parsePort(envOrDefault("ORDO_DB_PORT", "3306"));
    private static String databaseName = envOrDefault("ORDO_DB_NAME", "OrdoVector");
    private static String username = envOrDefault("ORDO_DB_USER", "root");
    private static String password = envOrDefault("ORDO_DB_PASS", "root123");

    private static String envOrDefault(String key, String fallback) {
        String val = System.getenv(key);
        return (val != null && !val.trim().isEmpty()) ? val.trim() : fallback;
    }

    private static int parsePort(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 3306;
        }
    }

    public static String getServerUrl() {
        return "jdbc:mysql://" + host + ":" + port +
               "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    public static String getJdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + databaseName +
               "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    public static String getHost() { return host; }
    public static int getPort() { return port; }
    public static String getDatabaseName() { return databaseName; }

    public static String getUsername() {
        return username;
    }

    public static void setUsername(String user) {
        username = user;
    }

    public static String getPassword() {
        return password;
    }

    public static void setPassword(String pass) {
        password = pass;
    }

    public static void setHost(String dbHost) {
        host = dbHost;
    }

    public static void setPort(int dbPort) {
        port = dbPort;
    }

    public static void setDatabaseName(String dbName) {
        databaseName = dbName;
    }
}

class DatabaseManager {
    private boolean dbAvailable = false;
    private boolean checkedConnection = false;
    private String lastError = "";

    public DatabaseManager() {
        testConnection();
    }

    public String getLastError() {
        return lastError;
    }

    /**
     * Attempts to establish a JDBC connection to MySQL and ensures the
     * OrdoVector database and required tables exist.
     */
    public boolean testConnection() {
        checkedConnection = true;
        lastError = "";
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
            // Step 1: Ensure database exists
            try (Connection serverConn = DriverManager.getConnection(
                    DatabaseConfig.getServerUrl(),
                    DatabaseConfig.getUsername(),
                    DatabaseConfig.getPassword());
                 Statement stmt = serverConn.createStatement()) {
                stmt.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + DatabaseConfig.getDatabaseName() + "`");
            }
            // Step 2: Connect to target database and ensure tables exist
            try (Connection conn = DriverManager.getConnection(
                    DatabaseConfig.getJdbcUrl(),
                    DatabaseConfig.getUsername(),
                    DatabaseConfig.getPassword())) {
                dbAvailable = (conn != null && !conn.isClosed());
                if (dbAvailable) {
                    ensureSchema(conn);
                    System.out.println("[DB INFO] Successfully connected to MySQL database: " + DatabaseConfig.getJdbcUrl());
                }
            }
        } catch (ClassNotFoundException e) {
            dbAvailable = false;
            lastError = "MySQL JDBC driver (mysql-connector-j) not found on classpath. Place it in lib/ and restart.";
            System.out.println("[DB NOTICE] " + lastError);
        } catch (SQLException e) {
            dbAvailable = false;
            lastError = "MySQL connection failed: " + e.getMessage();
            System.out.println("[DB NOTICE] " + lastError);
        }
        return dbAvailable;
    }

    private void ensureSchema(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS students (" +
                "  student_id VARCHAR(20) PRIMARY KEY," +
                "  student_name VARCHAR(100) NOT NULL," +
                "  department VARCHAR(100) NOT NULL," +
                "  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
                ")"
            );
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS workstations (" +
                "  workstation_id VARCHAR(20) PRIMARY KEY," +
                "  workstation_name VARCHAR(100) NOT NULL," +
                "  gpu_model VARCHAR(100) NOT NULL," +
                "  total_vram INT NOT NULL," +
                "  available_vram INT NOT NULL," +
                "  status VARCHAR(30) NOT NULL DEFAULT 'IDLE'" +
                ")"
            );
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS compute_jobs (" +
                "  job_id VARCHAR(20) PRIMARY KEY," +
                "  student_id VARCHAR(20) NOT NULL," +
                "  job_name VARCHAR(100) NOT NULL," +
                "  priority VARCHAR(30) NOT NULL," +
                "  required_vram INT NOT NULL," +
                "  execution_time INT NOT NULL," +
                "  submission_time BIGINT NOT NULL," +
                "  status VARCHAR(30) NOT NULL DEFAULT 'PENDING'," +
                "  assigned_workstation VARCHAR(20) DEFAULT NULL," +
                "  FOREIGN KEY (student_id) REFERENCES students(student_id) ON DELETE CASCADE," +
                "  FOREIGN KEY (assigned_workstation) REFERENCES workstations(workstation_id) ON DELETE SET NULL" +
                ")"
            );
        }
    }

    public boolean isDbAvailable() {
        return dbAvailable;
    }

    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
                DatabaseConfig.getJdbcUrl(),
                DatabaseConfig.getUsername(),
                DatabaseConfig.getPassword());
    }

    // =====================================================================
    // STUDENT DATABASE OPERATIONS
    // =====================================================================

    public void saveStudent(Student student) {
        if (!dbAvailable || student == null) return;

        String sql = "INSERT INTO students (student_id, student_name, department) VALUES (?, ?, ?) " +
                     "ON DUPLICATE KEY UPDATE student_name = VALUES(student_name), department = VALUES(department)";
        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, student.getStudentId());
            pstmt.setString(2, student.getStudentName());
            pstmt.setString(3, student.getDepartment());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to save student: " + e.getMessage());
        }
    }

    public List<Student> loadStudents() {
        List<Student> list = new ArrayList<>();
        if (!dbAvailable) return list;

        String sql = "SELECT student_id, student_name, department FROM students";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                list.add(new Student(
                        rs.getString("student_id"),
                        rs.getString("student_name"),
                        rs.getString("department")
                ));
            }
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to load students: " + e.getMessage());
        }
        return list;
    }

    // =====================================================================
    // WORKSTATION DATABASE OPERATIONS
    // =====================================================================

    public void saveWorkstation(Workstation ws) {
        if (!dbAvailable || ws == null) return;

        String sql = "INSERT INTO workstations (workstation_id, workstation_name, gpu_model, total_vram, available_vram, status) " +
                     "VALUES (?, ?, ?, ?, ?, ?) " +
                     "ON DUPLICATE KEY UPDATE workstation_name = VALUES(workstation_name), gpu_model = VALUES(gpu_model), " +
                     "total_vram = VALUES(total_vram), available_vram = VALUES(available_vram), status = VALUES(status)";
        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, ws.getWorkstationId());
            pstmt.setString(2, ws.getWorkstationName());
            pstmt.setString(3, ws.getGpuModel());
            pstmt.setInt(4, ws.getTotalVRAM());
            pstmt.setInt(5, ws.getAvailableVRAM());
            pstmt.setString(6, ws.getStatus());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to save workstation: " + e.getMessage());
        }
    }

    public void updateWorkstationVRAM(Workstation ws) {
        if (!dbAvailable || ws == null) return;

        String sql = "UPDATE workstations SET available_vram = ?, status = ? WHERE workstation_id = ?";
        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, ws.getAvailableVRAM());
            pstmt.setString(2, ws.getStatus());
            pstmt.setString(3, ws.getWorkstationId());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to update workstation VRAM: " + e.getMessage());
        }
    }

    public List<Workstation> loadWorkstations() {
        List<Workstation> list = new ArrayList<>();
        if (!dbAvailable) return list;

        String sql = "SELECT workstation_id, workstation_name, gpu_model, total_vram, available_vram, status FROM workstations";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                Workstation ws = new Workstation(
                        rs.getString("workstation_id"),
                        rs.getString("workstation_name"),
                        rs.getString("gpu_model"),
                        rs.getInt("total_vram")
                );
                ws.setAvailableVRAM(rs.getInt("available_vram"));
                ws.setStatus(rs.getString("status"));
                list.add(ws);
            }
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to load workstations: " + e.getMessage());
        }
        return list;
    }

    // =====================================================================
    // COMPUTE JOB DATABASE OPERATIONS
    // =====================================================================

    public void saveJob(ComputeJob job) {
        if (!dbAvailable || job == null) return;

        String sql = "INSERT INTO compute_jobs (job_id, student_id, job_name, priority, required_vram, " +
                     "execution_time, submission_time, status, assigned_workstation) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                     "ON DUPLICATE KEY UPDATE status = VALUES(status), assigned_workstation = VALUES(assigned_workstation)";
        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, job.getJobId());
            pstmt.setString(2, job.getStudentId());
            pstmt.setString(3, job.getJobName());
            pstmt.setString(4, job.getPriority().name());
            pstmt.setInt(5, job.getRequiredVRAM());
            pstmt.setInt(6, job.getExecutionTime());
            pstmt.setLong(7, job.getSubmissionTime());
            pstmt.setString(8, job.getStatus().name());
            pstmt.setString(9, "UNASSIGNED".equals(job.getAssignedWorkstationId()) ? null : job.getAssignedWorkstationId());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to save job: " + e.getMessage());
        }
    }

    public void updateJobStatus(String jobId, JobStatus status, String workstationId) {
        if (!dbAvailable || jobId == null) return;

        String sql = "UPDATE compute_jobs SET status = ?, assigned_workstation = ? WHERE job_id = ?";
        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, status.name());
            pstmt.setString(2, "NONE".equals(workstationId) || "UNASSIGNED".equals(workstationId) ? null : workstationId);
            pstmt.setString(3, jobId);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to update job status: " + e.getMessage());
        }
    }

    public List<ComputeJob> loadJobHistory() {
        List<ComputeJob> list = new ArrayList<>();
        if (!dbAvailable) return list;

        String sql = "SELECT job_id, student_id, job_name, priority, required_vram, execution_time, " +
                     "submission_time, status, assigned_workstation FROM compute_jobs ORDER BY submission_time ASC";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                JobPriority priority = JobPriority.valueOf(rs.getString("priority"));
                ComputeJob job = new ComputeJob(
                        rs.getString("job_id"),
                        rs.getString("student_id"),
                        rs.getString("job_name"),
                        priority,
                        rs.getInt("required_vram"),
                        rs.getInt("execution_time"),
                        rs.getLong("submission_time")
                );
                job.setStatus(JobStatus.valueOf(rs.getString("status")));
                String assigned = rs.getString("assigned_workstation");
                if (assigned != null) {
                    job.setAssignedWorkstationId(assigned);
                }
                list.add(job);
            }
        } catch (SQLException e) {
            System.out.println("[DB ERROR] Failed to load job history: " + e.getMessage());
        }
        return list;
    }
}
