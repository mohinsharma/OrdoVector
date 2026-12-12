import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * =====================================================================
 * JobModule.java
 * =====================================================================
 * Contains:
 * - JobPriority enum (FINAL_YEAR_THESIS, LAB_ASSIGNMENT, PERSONAL_PRACTICE)
 * - JobStatus enum (PENDING, RUNNING, COMPLETED, FAILED, CANCELLED)
 * - Custom Exceptions: OutOfGPUMemoryException, JobTimeoutException
 * - ComputeJob class (POJO for cluster jobs)
 * - JobComparator class (Priority -> Lower VRAM -> Earlier Submission)
 * - JobManager class (Thread-safe PriorityQueue management and tracking)
 * 
 * Part of ORDO VECTOR: GPU Cluster & Lab Workstation Job Scheduler
 */

// Enum defining the 3 strict priority tiers
enum JobPriority {
    FINAL_YEAR_THESIS(1, "Final Year Thesis (Highest)"),
    LAB_ASSIGNMENT(2, "Lab Assignment (Medium)"),
    PERSONAL_PRACTICE(3, "Personal Practice (Lowest)");

    private final int rank;
    private final String displayName;

    JobPriority(int rank, String displayName) {
        this.rank = rank;
        this.displayName = displayName;
    }

    public int getRank() {
        return rank;
    }

    public String getDisplayName() {
        return displayName;
    }
}

// Enum defining lifecycle stages of a compute job
enum JobStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

// Custom Exception 1: OutOfGPUMemoryException
class OutOfGPUMemoryException extends Exception {
    public OutOfGPUMemoryException(String message) {
        super(message);
    }
}

// Custom Exception 2: JobTimeoutException
class JobTimeoutException extends Exception {
    public JobTimeoutException(String message) {
        super(message);
    }
}

// Core Entity: ComputeJob
class ComputeJob {
    private String jobId;
    private String studentId;
    private String jobName;
    private JobPriority priority;
    private int requiredVRAM; // in GB
    private int executionTime; // in seconds
    private long submissionTime; // in milliseconds
    private JobStatus status;
    private String assignedWorkstationId;
    private int maxTimeoutSeconds; // execution timeout threshold

    public ComputeJob(String jobId, String studentId, String jobName, JobPriority priority,
                      int requiredVRAM, int executionTime, long submissionTime) {
        this.jobId = jobId;
        this.studentId = studentId;
        this.jobName = jobName;
        this.priority = priority;
        this.requiredVRAM = requiredVRAM;
        this.executionTime = executionTime;
        this.submissionTime = submissionTime;
        this.status = JobStatus.PENDING;
        this.assignedWorkstationId = "UNASSIGNED";
        this.maxTimeoutSeconds = 8; // Default threshold for timeout checks
    }

    // Getters and Setters
    public String getJobId() {
        return jobId;
    }

    public void setJobId(String jobId) {
        this.jobId = jobId;
    }

    public String getStudentId() {
        return studentId;
    }

    public void setStudentId(String studentId) {
        this.studentId = studentId;
    }

    public String getJobName() {
        return jobName;
    }

    public void setJobName(String jobName) {
        this.jobName = jobName;
    }

    public JobPriority getPriority() {
        return priority;
    }

    public void setPriority(JobPriority priority) {
        this.priority = priority;
    }

    public int getRequiredVRAM() {
        return requiredVRAM;
    }

    public void setRequiredVRAM(int requiredVRAM) {
        this.requiredVRAM = requiredVRAM;
    }

    public int getExecutionTime() {
        return executionTime;
    }

    public void setExecutionTime(int executionTime) {
        this.executionTime = executionTime;
    }

    public long getSubmissionTime() {
        return submissionTime;
    }

    public void setSubmissionTime(long submissionTime) {
        this.submissionTime = submissionTime;
    }

    public JobStatus getStatus() {
        return status;
    }

    public void setStatus(JobStatus status) {
        this.status = status;
    }

    public String getAssignedWorkstationId() {
        return assignedWorkstationId;
    }

    public void setAssignedWorkstationId(String assignedWorkstationId) {
        this.assignedWorkstationId = assignedWorkstationId;
    }

    public int getMaxTimeoutSeconds() {
        return maxTimeoutSeconds;
    }

    public void setMaxTimeoutSeconds(int maxTimeoutSeconds) {
        this.maxTimeoutSeconds = maxTimeoutSeconds;
    }

    public String getFormattedSubmissionTime() {
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");
        return sdf.format(new Date(submissionTime));
    }

    @Override
    public String toString() {
        return String.format("[%s] %s | Priority: %s | VRAM: %dGB | Exec: %ds | Status: %s | Node: %s",
                jobId, jobName, priority.name(), requiredVRAM, executionTime, status.name(), assignedWorkstationId);
    }
}

/**
 * Custom Comparator for Job Scheduling:
 * 1. Job Priority: Lower rank value = Higher priority (Thesis > Assignment > Practice)
 * 2. Lower VRAM requirement first (Efficient bin-packing)
 * 3. Earlier submission time first (FIFO fairness for ties)
 */
class JobComparator implements Comparator<ComputeJob> {
    @Override
    public int compare(ComputeJob j1, ComputeJob j2) {
        // Criterion 1: Priority rank
        int priorityComparison = Integer.compare(j1.getPriority().getRank(), j2.getPriority().getRank());
        if (priorityComparison != 0) {
            return priorityComparison;
        }

        // Criterion 2: Lower VRAM requirement first
        int vramComparison = Integer.compare(j1.getRequiredVRAM(), j2.getRequiredVRAM());
        if (vramComparison != 0) {
            return vramComparison;
        }

        // Criterion 3: Earlier submission time first
        return Long.compare(j1.getSubmissionTime(), j2.getSubmissionTime());
    }
}

/**
 * Thread-safe manager for Job submission, queueing, and status tracking.
 */
class JobManager {
    // PriorityQueue storing all pending jobs waiting for GPU resources
    private final PriorityQueue<ComputeJob> pendingQueue;

    // Map storing all jobs (both pending, active, and completed) for lookup
    private final Map<String, ComputeJob> allJobsMap;

    public JobManager() {
        this.pendingQueue = new PriorityQueue<>(new JobComparator());
        this.allJobsMap = new LinkedHashMap<>();
    }

    // Submit a new job to the cluster
    public synchronized boolean submitJob(ComputeJob job) {
        if (job == null || job.getJobId() == null) {
            return false;
        }
        if (allJobsMap.containsKey(job.getJobId())) {
            return false; // Duplicate job ID
        }

        job.setStatus(JobStatus.PENDING);
        allJobsMap.put(job.getJobId(), job);
        pendingQueue.offer(job);
        return true;
    }

    // Restore a persisted job from MySQL preserving its actual status
    public synchronized boolean restoreJob(ComputeJob job) {
        if (job == null || job.getJobId() == null) {
            return false;
        }
        if (allJobsMap.containsKey(job.getJobId())) {
            return false;
        }
        allJobsMap.put(job.getJobId(), job);
        if (job.getStatus() == JobStatus.PENDING) {
            pendingQueue.offer(job);
        }
        return true;
    }

    // Thread-safe poll of the highest priority job from the queue
    public synchronized ComputeJob pollNextJob() {
        return pendingQueue.poll();
    }

    // Re-queue a job if all workstations are temporarily busy
    public synchronized void reQueueJob(ComputeJob job) {
        if (job != null && job.getStatus() == JobStatus.PENDING) {
            pendingQueue.offer(job);
        }
    }

    // Cancel a pending job
    public synchronized boolean cancelJob(String jobId) {
        ComputeJob job = allJobsMap.get(jobId);
        if (job != null && job.getStatus() == JobStatus.PENDING) {
            job.setStatus(JobStatus.CANCELLED);
            pendingQueue.remove(job);
            return true;
        }
        return false;
    }

    // Update status and assigned node
    public synchronized void updateJobStatus(String jobId, JobStatus newStatus, String workstationId) {
        ComputeJob job = allJobsMap.get(jobId);
        if (job != null) {
            job.setStatus(newStatus);
            if (workstationId != null) {
                job.setAssignedWorkstationId(workstationId);
            }
        }
    }

    public synchronized ComputeJob getJob(String jobId) {
        return allJobsMap.get(jobId);
    }

    public synchronized List<ComputeJob> getAllJobs() {
        return new ArrayList<>(allJobsMap.values());
    }

    public synchronized List<ComputeJob> getPendingJobs() {
        // Return a copy sorted by the same comparator
        List<ComputeJob> pendingList = new ArrayList<>(pendingQueue);
        pendingList.sort(new JobComparator());
        return pendingList;
    }

    public synchronized int getPendingCount() {
        return pendingQueue.size();
    }

    public synchronized int getCompletedCount() {
        int count = 0;
        for (ComputeJob job : allJobsMap.values()) {
            if (job.getStatus() == JobStatus.COMPLETED) {
                count++;
            }
        }
        return count;
    }

    public synchronized int getFailedCount() {
        int count = 0;
        for (ComputeJob job : allJobsMap.values()) {
            if (job.getStatus() == JobStatus.FAILED) {
                count++;
            }
        }
        return count;
    }

    public synchronized void displayAllJobs() {
        if (allJobsMap.isEmpty()) {
            System.out.println("No jobs in system.");
            return;
        }

        System.out.println("\n-------------------------------- ALL COMPUTE JOBS --------------------------------");
        System.out.printf("%-8s %-10s %-22s %-18s %-8s %-8s %-12s %-10s%n",
                "Job ID", "Student", "Job Name", "Priority", "VRAM", "Time(s)", "Status", "Node");
        System.out.println("----------------------------------------------------------------------------------");
        for (ComputeJob j : allJobsMap.values()) {
            System.out.printf("%-8s %-10s %-22s %-18s %-8s %-8s %-12s %-10s%n",
                    j.getJobId(), j.getStudentId(), j.getJobName(),
                    j.getPriority().name(), j.getRequiredVRAM() + " GB", j.getExecutionTime() + "s",
                    j.getStatus().name(), j.getAssignedWorkstationId());
        }
        System.out.println("----------------------------------------------------------------------------------\n");
    }

    public synchronized void displayPendingJobs() {
        List<ComputeJob> pendingList = getPendingJobs();
        if (pendingList.isEmpty()) {
            System.out.println("No pending jobs in queue.");
            return;
        }

        System.out.println("\n--------------------------- PENDING JOBS (PRIORITY QUEUE) ---------------------------");
        System.out.printf("%-8s %-10s %-22s %-18s %-8s %-10s %-10s%n",
                "Job ID", "Student", "Job Name", "Priority", "VRAM", "Submitted", "Status");
        System.out.println("-------------------------------------------------------------------------------------");
        for (ComputeJob j : pendingList) {
            System.out.printf("%-8s %-10s %-22s %-18s %-8s %-10s %-10s%n",
                    j.getJobId(), j.getStudentId(), j.getJobName(),
                    j.getPriority().name(), j.getRequiredVRAM() + " GB", j.getFormattedSubmissionTime(), j.getStatus().name());
        }
        System.out.println("-------------------------------------------------------------------------------------\n");
    }
}
