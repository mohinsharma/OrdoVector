import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * =====================================================================
 * StudentModule.java
 * =====================================================================
 * Contains:
 * - Student class (POJO with studentId, studentName, department)
 * - StudentManager class (Registration, validation, retrieval)
 * 
 * Part of ORDO VECTOR: GPU Cluster & Lab Workstation Job Scheduler
 */

class Student {
    private String studentId;
    private String studentName;
    private String department;

    public Student(String studentId, String studentName, String department) {
        this.studentId = studentId;
        this.studentName = studentName;
        this.department = department;
    }

    // Getters and Setters
    public String getStudentId() {
        return studentId;
    }

    public void setStudentId(String studentId) {
        this.studentId = studentId;
    }

    public String getStudentName() {
        return studentName;
    }

    public void setStudentName(String studentName) {
        this.studentName = studentName;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    @Override
    public String toString() {
        return String.format("[%s] %s (%s)", studentId, studentName, department);
    }
}

class StudentManager {
    // Thread-safe map to store registered students by their ID
    private final Map<String, Student> studentMap = new LinkedHashMap<>();

    public synchronized boolean registerStudent(Student student) {
        if (student == null || student.getStudentId() == null || student.getStudentId().trim().isEmpty()) {
            return false;
        }
        String cleanId = student.getStudentId().trim();
        // Check case-insensitively to prevent duplicate IDs with different casing
        for (String key : studentMap.keySet()) {
            if (key.equalsIgnoreCase(cleanId)) {
                return false; // Student ID already exists
            }
        }
        student.setStudentId(cleanId.toUpperCase()); // Store canonical uppercase ID
        studentMap.put(cleanId.toUpperCase(), student);
        return true;
    }

    public synchronized Student getStudent(String studentId) {
        if (studentId == null) return null;
        String cleanId = studentId.trim();
        for (Map.Entry<String, Student> entry : studentMap.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(cleanId)) {
                return entry.getValue();
            }
        }
        return null;
    }

    public synchronized boolean isValidStudent(String studentId) {
        if (studentId == null) return false;
        String cleanId = studentId.trim();
        for (String key : studentMap.keySet()) {
            if (key.equalsIgnoreCase(cleanId)) {
                return true;
            }
        }
        return false;
    }

    public synchronized List<String> getRegisteredStudentIds() {
        return new ArrayList<>(studentMap.keySet());
    }

    public synchronized List<Student> getAllStudents() {
        return new ArrayList<>(studentMap.values());
    }

    public synchronized void displayAllStudents() {
        if (studentMap.isEmpty()) {
            System.out.println("No students registered yet.");
            return;
        }

        System.out.println("\n----------------- REGISTERED STUDENTS -----------------");
        System.out.printf("%-10s %-25s %-30s%n", "Student ID", "Name", "Department");
        System.out.println("-------------------------------------------------------");
        for (Student s : studentMap.values()) {
            System.out.printf("%-10s %-25s %-30s%n", s.getStudentId(), s.getStudentName(), s.getDepartment());
        }
        System.out.println("-------------------------------------------------------\n");
    }
}
