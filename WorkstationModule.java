import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;

/**
 * =====================================================================
 * WorkstationModule.java
 * =====================================================================
 * Contains:
 * - Workstation class (Hardware entity, VRAM management)
 * - WorkstationManager class (HashMap<String, Workstation> storage)
 * - WorkerThread class (Executes jobs from PriorityQueue on workstations)
 * - StudentSubmissionThread class (Simulates concurrent student job submissions)
 * - ClusterScheduler class (Manages worker pool and execution lifecycle)
 * 
 * Part of ORDO VECTOR: GPU Cluster & Lab Workstation Job Scheduler
 */

class Workstation {
    private String workstationId;
    private String workstationName;
    private String gpuModel;
    private int totalVRAM;     // in GB
    private int availableVRAM; // in GB
    private String status;     // IDLE, BUSY, OFFLINE

    public Workstation(String workstationId, String workstationName, String gpuModel, int totalVRAM) {
        this.workstationId = workstationId;
        this.workstationName = workstationName;
        this.gpuModel = gpuModel;
        this.totalVRAM = totalVRAM;
        this.availableVRAM = totalVRAM;
        this.status = "IDLE";
    }

    // Getters and Setters
    public String getWorkstationId() {
        return workstationId;
    }

    public void setWorkstationId(String workstationId) {
        this.workstationId = workstationId;
    }

    public String getWorkstationName() {
        return workstationName;
    }

    public void setWorkstationName(String workstationName) {
        this.workstationName = workstationName;
    }

    public String getGpuModel() {
        return gpuModel;
    }

    public void setGpuModel(String gpuModel) {
        this.gpuModel = gpuModel;
    }

    public synchronized int getTotalVRAM() {
        return totalVRAM;
    }

    public synchronized void setTotalVRAM(int totalVRAM) {
        this.totalVRAM = totalVRAM;
    }

    public synchronized int getAvailableVRAM() {
        return availableVRAM;
    }

    public synchronized void setAvailableVRAM(int availableVRAM) {
        this.availableVRAM = availableVRAM;
    }

    public synchronized String getStatus() {
        return status;
    }

    public synchronized void setStatus(String status) {
        this.status = status;
    }

    // Check if workstation can accommodate the required VRAM
    public synchronized boolean canAccommodate(int vram) {
        return this.availableVRAM >= vram;
    }

    // Allocate VRAM - synchronized to prevent GPU memory over-allocation
    public synchronized void allocateVRAM(int vram) throws OutOfGPUMemoryException {
        if (vram > this.availableVRAM) {
            throw new OutOfGPUMemoryException("Insufficient VRAM on " + workstationId + 
                    ". Requested: " + vram + " GB, Available: " + this.availableVRAM + " GB.");
        }
        this.availableVRAM -= vram;
        if (this.availableVRAM == 0) {
            this.status = "BUSY";
        } else {
            this.status = "RUNNING";
        }
    }

    // Release VRAM after job completion
    public synchronized void releaseVRAM(int vram) {
        this.availableVRAM = Math.min(this.totalVRAM, this.availableVRAM + vram);
        if (this.availableVRAM == this.totalVRAM) {
            this.status = "IDLE";
        } else {
            this.status = "RUNNING";
        }
    }

    @Override
    public synchronized String toString() {
        return String.format("[%s] %s | GPU: %s | Total: %d GB | Available: %d GB | Status: %s",
                workstationId, workstationName, gpuModel, totalVRAM, availableVRAM, status);
    }
}

/**
 * Manages all GPU workstations in the cluster using HashMap<String, Workstation>.
 */
class WorkstationManager {
    // HashMap storing workstations indexed by their unique workstation ID
    private final HashMap<String, Workstation> workstationMap = new HashMap<>();

    public synchronized void registerWorkstation(Workstation ws) {
        if (ws != null && ws.getWorkstationId() != null) {
            workstationMap.put(ws.getWorkstationId(), ws);
        }
    }

    public synchronized Workstation getWorkstation(String id) {
        return workstationMap.get(id);
    }

    public synchronized Collection<Workstation> getAllWorkstations() {
        return new ArrayList<>(workstationMap.values());
    }

    // Returns the maximum VRAM capacity available on any single node in the cluster
    public synchronized int getMaxClusterVRAM() {
        int max = 0;
        for (Workstation ws : workstationMap.values()) {
            if (ws.getTotalVRAM() > max) {
                max = ws.getTotalVRAM();
            }
        }
        return max;
    }

    // Finds a workstation currently having enough free VRAM for the job
    public synchronized Workstation findSuitableWorkstation(int requiredVRAM) {
        for (Workstation ws : workstationMap.values()) {
            synchronized (ws) {
                if (ws.canAccommodate(requiredVRAM)) {
                    return ws;
                }
            }
        }
        return null;
    }

    public synchronized void displayAllWorkstations() {
        if (workstationMap.isEmpty()) {
            System.out.println("No workstations registered.");
            return;
        }

        System.out.println("\n----------------------------- GPU WORKSTATIONS CLUSTER -----------------------------");
        System.out.printf("%-10s %-15s %-32s %-12s %-14s %-10s%n",
                "Node ID", "Name", "GPU Model", "Total VRAM", "Avail VRAM", "Status");
        System.out.println("------------------------------------------------------------------------------------");
        for (Workstation ws : workstationMap.values()) {
            System.out.printf("%-10s %-15s %-32s %-12s %-14s %-10s%n",
                    ws.getWorkstationId(), ws.getWorkstationName(), ws.getGpuModel(),
                    ws.getTotalVRAM() + " GB", ws.getAvailableVRAM() + " GB", ws.getStatus());
        }
        System.out.println("------------------------------------------------------------------------------------\n");
    }
}

/**
 * Worker thread that retrieves jobs from the PriorityQueue and executes them on suitable workstations.
 */
class WorkerThread extends Thread {
    private final String workerId;
    private final JobManager jobManager;
    private final WorkstationManager workstationManager;
    private final DatabaseManager databaseManager;
    private volatile boolean running = true;
    private static final Object resourceLock = new Object();

    public WorkerThread(String workerId, JobManager jobManager, WorkstationManager workstationManager,
                        DatabaseManager databaseManager) {
        super(workerId);
        this.workerId = workerId;
        this.jobManager = jobManager;
        this.workstationManager = workstationManager;
        this.databaseManager = databaseManager;
    }

    public void stopWorker() {
        this.running = false;
        this.interrupt();
    }

    @Override
    public void run() {
        int consecutiveRetries = 0;
        final int MAX_RETRIES = 5;

        while (running && !isInterrupted()) {
            ComputeJob job = null;

            // Step 1: Thread-safe polling of next pending job from PriorityQueue
            synchronized (jobManager) {
                if (jobManager.getPendingCount() == 0) {
                    break; // No pending jobs left
                }
                job = jobManager.pollNextJob();
            }

            if (job == null) {
                break;
            }

            // Step 2: Validate if cluster can EVER accommodate this job
            int maxClusterVRAM = workstationManager.getMaxClusterVRAM();
            if (job.getRequiredVRAM() > maxClusterVRAM) {
                try {
                    throw new OutOfGPUMemoryException("Job " + job.getJobId() + " (" + job.getJobName() + 
                            ") requires " + job.getRequiredVRAM() + " GB VRAM, but cluster max node is only " + maxClusterVRAM + " GB.");
                } catch (OutOfGPUMemoryException ex) {
                    System.out.printf("[%s] [ERROR] %s%n", workerId, ex.getMessage());
                    jobManager.updateJobStatus(job.getJobId(), JobStatus.FAILED, "NONE");
                    if (databaseManager != null) {
                        databaseManager.updateJobStatus(job.getJobId(), JobStatus.FAILED, "NONE");
                    }
                    continue;
                }
            }

            // Step 3: Find a suitable workstation and execute
            Workstation assignedNode = null;
            synchronized (resourceLock) {
                assignedNode = workstationManager.findSuitableWorkstation(job.getRequiredVRAM());
            }

            if (assignedNode == null) {
                // All capable workstations are temporarily busy with other jobs.
                // Re-queue the job without losing it.
                jobManager.reQueueJob(job);
                consecutiveRetries++;

                if (consecutiveRetries >= MAX_RETRIES) {
                    // Back off slightly to allow running jobs to release VRAM
                    try {
                        Thread.sleep(600);
                    } catch (InterruptedException e) {
                        break;
                    }
                    consecutiveRetries = 0;
                }
                continue;
            }

            // Reset retry counter once node is found
            consecutiveRetries = 0;

            // Step 4: Synchronize strictly on the target workstation to safely allocate VRAM
            boolean allocated = false;
            synchronized (assignedNode) {
                try {
                    assignedNode.allocateVRAM(job.getRequiredVRAM());
                    allocated = true;
                } catch (OutOfGPUMemoryException e) {
                    // Concurrency race: another worker took memory right before lock
                    jobManager.reQueueJob(job);
                    continue;
                }
            }

            if (allocated) {
                // Update in-memory and database status to RUNNING
                jobManager.updateJobStatus(job.getJobId(), JobStatus.RUNNING, assignedNode.getWorkstationId());
                if (databaseManager != null) {
                    databaseManager.updateJobStatus(job.getJobId(), JobStatus.RUNNING, assignedNode.getWorkstationId());
                    databaseManager.updateWorkstationVRAM(assignedNode);
                }

                System.out.printf("[%s] Picked job %s%n", workerId, job.getJobId());
                System.out.printf("[%s] Assigned %s (%s)%n", workerId, assignedNode.getWorkstationId(), assignedNode.getWorkstationName());
                System.out.printf("[%s] Allocated %d GB VRAM (Remaining: %d GB)%n",
                        workerId, job.getRequiredVRAM(), assignedNode.getAvailableVRAM());
                System.out.printf("[%s] Executing job...%n", workerId);

                boolean executionSuccess = false;
                try {
                    // Check simulated timeout threshold
                    if (job.getExecutionTime() > job.getMaxTimeoutSeconds()) {
                        throw new JobTimeoutException("Job " + job.getJobId() + " execution time (" +
                                job.getExecutionTime() + "s) exceeds timeout threshold (" +
                                job.getMaxTimeoutSeconds() + "s)!");
                    }

                    // Simulate GPU compute using Thread.sleep
                    Thread.sleep(job.getExecutionTime() * 1000L);
                    executionSuccess = true;

                } catch (JobTimeoutException te) {
                    System.out.printf("[%s] [TIMEOUT ERROR] %s%n", workerId, te.getMessage());
                    jobManager.updateJobStatus(job.getJobId(), JobStatus.FAILED, assignedNode.getWorkstationId());
                    if (databaseManager != null) {
                        databaseManager.updateJobStatus(job.getJobId(), JobStatus.FAILED, assignedNode.getWorkstationId());
                    }
                } catch (InterruptedException ie) {
                    System.out.printf("[%s] Job %s was interrupted.%n", workerId, job.getJobId());
                    jobManager.updateJobStatus(job.getJobId(), JobStatus.FAILED, assignedNode.getWorkstationId());
                } finally {
                    // Step 5: Always release VRAM safely in synchronized block
                    synchronized (assignedNode) {
                        assignedNode.releaseVRAM(job.getRequiredVRAM());
                    }

                    if (executionSuccess) {
                        jobManager.updateJobStatus(job.getJobId(), JobStatus.COMPLETED, assignedNode.getWorkstationId());
                        if (databaseManager != null) {
                            databaseManager.updateJobStatus(job.getJobId(), JobStatus.COMPLETED, assignedNode.getWorkstationId());
                        }
                        System.out.println();
                        System.out.printf("[%s] Job %s completed!%n", workerId, job.getJobId());
                        System.out.printf("[%s] Released %d GB VRAM on %s%n%n",
                                workerId, job.getRequiredVRAM(), assignedNode.getWorkstationId());
                    }

                    if (databaseManager != null) {
                        databaseManager.updateWorkstationVRAM(assignedNode);
                    }

                    // Wake up any threads waiting for resources
                    synchronized (resourceLock) {
                        resourceLock.notifyAll();
                    }
                }
            }
        }
    }
}

/**
 * Thread that simulates a student submitting a batch of jobs concurrently.
 */
class StudentSubmissionThread extends Thread {
    private final String studentId;
    private final List<ComputeJob> jobsToSubmit;
    private final JobManager jobManager;
    private final DatabaseManager databaseManager;

    public StudentSubmissionThread(String studentId, List<ComputeJob> jobsToSubmit,
                                   JobManager jobManager, DatabaseManager databaseManager) {
        super("StudentThread-" + studentId);
        this.studentId = studentId;
        this.jobsToSubmit = jobsToSubmit;
        this.jobManager = jobManager;
        this.databaseManager = databaseManager;
    }

    @Override
    public void run() {
        for (ComputeJob job : jobsToSubmit) {
            boolean ok = jobManager.submitJob(job);
            if (ok) {
                if (databaseManager != null) {
                    databaseManager.saveJob(job);
                }
                System.out.printf("[%s] Submitted job %s: '%s' (Priority: %s, VRAM: %d GB)%n",
                        getName(), job.getJobId(), job.getJobName(), job.getPriority().name(), job.getRequiredVRAM());
            }
            try {
                Thread.sleep(150); // slight stagger between submissions
            } catch (InterruptedException ignored) {
            }
        }
    }
}

/**
 * Orchestrator for the GPU Cluster scheduler execution.
 */
class ClusterScheduler {
    private final JobManager jobManager;
    private final WorkstationManager workstationManager;
    private final DatabaseManager databaseManager;

    public ClusterScheduler(JobManager jobManager, WorkstationManager workstationManager, DatabaseManager databaseManager) {
        this.jobManager = jobManager;
        this.workstationManager = workstationManager;
        this.databaseManager = databaseManager;
    }

    public void runScheduler(int numWorkers) {
        int pending = jobManager.getPendingCount();
        if (pending == 0) {
            System.out.println("\n[!] No pending jobs to execute. Submit compute jobs first!\n");
            return;
        }

        System.out.println("\n---------- SCHEDULER ----------");
        System.out.printf("Starting GPU Cluster Scheduler with %d worker threads for %d pending jobs...%n%n",
                numWorkers, pending);

        List<WorkerThread> workers = new ArrayList<>();
        for (int i = 1; i <= numWorkers; i++) {
            WorkerThread worker = new WorkerThread("Worker-" + i, jobManager, workstationManager, databaseManager);
            workers.add(worker);
            worker.start();
        }

        // Wait for all worker threads to complete their execution
        for (WorkerThread worker : workers) {
            try {
                worker.join();
            } catch (InterruptedException e) {
                System.out.println("Scheduler interrupted while waiting for workers.");
            }
        }

        // Display final summary matching required specification
        System.out.println("---------- SUMMARY ----------");
        System.out.println("Completed Jobs: " + jobManager.getCompletedCount());
        System.out.println("Failed Jobs:    " + jobManager.getFailedCount());
        System.out.println("Pending Jobs:   " + jobManager.getPendingCount());
        System.out.println("-----------------------------\n");
    }
}
