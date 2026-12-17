package dev.canopii.kingdomnpcs.storage;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Single background thread for all disk I/O, so writes to one file are ordered and the main thread
 * never blocks on the disk.
 */
public final class IoExecutor {

    private final ExecutorService executor;
    private final Logger logger;

    public IoExecutor(Logger logger) {
        this.logger = logger;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "KingdomNPCs-IO");
            thread.setDaemon(true);
            return thread;
        });
    }

    public CompletableFuture<Void> run(IoTask task) {
        return CompletableFuture.runAsync(() -> {
            try {
                task.run();
            } catch (Exception e) {
                logger.log(Level.SEVERE, "Background I/O failed", e);
                throw new java.util.concurrent.CompletionException(e);
            }
        }, executor);
    }

    public <T> CompletableFuture<T> supply(Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(supplier, executor);
    }

    /** Waits for queued work (used on shutdown). */
    public void shutdown(long timeoutSeconds) {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
                logger.warning("Background I/O did not finish within " + timeoutSeconds + "s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @FunctionalInterface
    public interface IoTask {
        void run() throws Exception;
    }
}
