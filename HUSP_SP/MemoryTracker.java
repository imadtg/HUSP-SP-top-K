package HUSP_SP;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Standalone utility class to track peak memory consumption during algorithm execution.
 * This class can be easily included in any Java project.
 * 
 * Usage:
 * 1. Create an instance: MemoryTracker tracker = new MemoryTracker();
 * 2. Start monitoring: tracker.startMonitoring();
 * 3. Execute your algorithm
 * 4. Stop monitoring: tracker.stopMonitoring();
 * 5. Get results: tracker.getPeakMemoryMB();
 */
public class MemoryTracker {
    private static final Runtime runtime = Runtime.getRuntime();
    private static final MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
    
    private final AtomicLong peakMemory = new AtomicLong(0);
    private final AtomicBoolean monitoring = new AtomicBoolean(false);
    private final long intervalMs;
    private Thread monitorThread;
    private long initialMemory = 0;
    
    /**
     * Constructor with default sampling interval of 1ms
     */
    public MemoryTracker() {
        this(1); // 1ms default interval
    }
    
    /**
     * Constructor with custom sampling interval
     * @param intervalMs Sampling interval in milliseconds
     */
    public MemoryTracker(long intervalMs) {
        this.intervalMs = intervalMs;
    }
    
    /**
     * Start memory monitoring in a separate thread.
     * This should be called before executing the algorithm you want to measure.
     */
    public void startMonitoring() {
        // Force garbage collection before measurement for more accurate baseline
        System.gc();
        
        // Record initial memory state
        initialMemory = getCurrentMemoryUsage();
        peakMemory.set(initialMemory);
        monitoring.set(true);
        
        monitorThread = new Thread(() -> {
            while (monitoring.get()) {
                try {
                    long currentMemory = getCurrentMemoryUsage();
                    
                    // Update peak memory if current is higher
                    peakMemory.updateAndGet(peak -> Math.max(peak, currentMemory));
                    
                    Thread.sleep(intervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    // Continue monitoring even if there's an error
                }
            }
        });
        
        monitorThread.setDaemon(true);
        monitorThread.start();
    }
    
    /**
     * Stop memory monitoring.
     * This should be called after your algorithm finishes execution.
     */
    public void stopMonitoring() {
        monitoring.set(false);
        if (monitorThread != null) {
            try {
                monitorThread.join(1000); // Wait up to 1 second
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
    
    /**
     * Get current memory usage in MB
     * @return Current memory usage in megabytes
     */
    private long getCurrentMemoryUsage() {
        // Method 1: Using Runtime (heap memory)
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        long usedMemory = totalMemory - freeMemory;
        
        // Method 2: Using MemoryMXBean (more comprehensive)
        MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
        MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();
        
        long totalUsed = heapUsage.getUsed() + nonHeapUsage.getUsed();
        
        // Convert to MB and return the higher value for safety
        return Math.max(usedMemory, totalUsed) / (1024 * 1024);
    }
    
    /**
     * Get peak memory usage in MB since monitoring started
     * @return Peak memory usage in megabytes
     */
    public long getPeakMemoryMB() {
        return peakMemory.get();
    }
    
    /**
     * Get the additional memory consumed (peak - initial)
     * @return Additional memory consumed in megabytes
     */
    public long getAdditionalMemoryMB() {
        return peakMemory.get() - initialMemory;
    }
    
    /**
     * Get initial memory usage when monitoring started
     * @return Initial memory usage in megabytes
     */
    public long getInitialMemoryMB() {
        return initialMemory;
    }
    
    /**
     * Check if monitoring is currently active
     * @return true if monitoring is active, false otherwise
     */
    public boolean isMonitoring() {
        return monitoring.get();
    }
    
    /**
     * Reset the tracker (useful for multiple measurements)
     */
    public void reset() {
        if (monitoring.get()) {
            stopMonitoring();
        }
        peakMemory.set(0);
        initialMemory = 0;
    }
    
    /**
     * Get a formatted string with memory information
     * @return Formatted string with initial, peak, and additional memory usage
     */
    public String getMemoryReport() {
        return String.format(
            "Memory Report - Initial: %d MB, Peak: %d MB, Additional: %d MB",
            getInitialMemoryMB(),
            getPeakMemoryMB(),
            getAdditionalMemoryMB()
        );
    }
    
    /**
     * Print memory report to console
     */
    public void printMemoryReport() {
        System.out.println(getMemoryReport());
    }
}