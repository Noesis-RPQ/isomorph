package dev.isomorph.mc;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

public final class IsomorphParallelExtract {
    @FunctionalInterface
    public interface RangeTask {
        void run(int workerId, int start, int end);
    }

    private static final int WORKER_COUNT = Boolean.parseBoolean(System.getProperty("isomorph.parallelExtract", "true"))
            ? Math.min(8, Math.max(0, (Runtime.getRuntime().availableProcessors() - 2) / 2))
            : 0;
    private static final int TOTAL_THREADS = WORKER_COUNT + 1;

    private static final Thread[] WORKERS = new Thread[WORKER_COUNT];
    private static final AtomicInteger GENERATION = new AtomicInteger(0);
    private static final AtomicInteger REMAINING = new AtomicInteger(0);
    private static volatile RangeTask activeTask;
    private static volatile int activeTotal;
    private static volatile int activeEnd0;
    private static volatile int activeThreads;
    private static volatile boolean started;

    private IsomorphParallelExtract() {}

    public static int maxThreads() {
        return TOTAL_THREADS;
    }

    public static void parallelFor(int total, int minPerThread, RangeTask task) {
        dispatch(total, minPerThread, false, task);
    }

    public static void parallelForSkewed(int total, int minPerThread, RangeTask task) {
        dispatch(total, minPerThread, true, task);
    }

    private static void dispatch(int total, int minPerThread, boolean skewed, RangeTask task) {
        if (total <= 0) {
            return;
        }
        if (WORKER_COUNT == 0 || total < minPerThread * 2) {
            task.run(0, 0, total);
            return;
        }
        ensureStarted();
        int threads = Math.min(TOTAL_THREADS, total / minPerThread);
        if (threads <= 1) {
            task.run(0, 0, total);
            return;
        }
        int end0 = skewed ? (total / (threads << 1)) : (total / threads);
        activeTask = task;
        activeTotal = total;
        activeEnd0 = end0;
        activeThreads = threads;
        REMAINING.set(threads - 1);
        GENERATION.incrementAndGet();
        for (int w = 0; w < threads - 1; w++) {
            LockSupport.unpark(WORKERS[w]);
        }

        if (end0 > 0) {
            task.run(0, 0, end0);
        }

        int spin = 0;
        while (REMAINING.get() > 0) {
            if (++spin < 256) {
                Thread.onSpinWait();
            } else {
                Thread.yield();
            }
        }
        activeTask = null;
    }

    private static void ensureStarted() {
        if (started) {
            return;
        }
        synchronized (IsomorphParallelExtract.class) {
            if (started) {
                return;
            }
            for (int w = 0; w < WORKER_COUNT; w++) {
                final int workerId = w + 1;
                Thread t = new Thread(() -> workerLoop(workerId), "Isomorph-Extract-" + workerId);
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY);
                WORKERS[w] = t;
                t.start();
            }
            started = true;
        }
    }

    private static void workerLoop(int workerId) {
        int seenGen = 0;
        while (true) {
            int gen = GENERATION.get();
            if (gen == seenGen) {
                int spin = 0;
                while ((gen = GENERATION.get()) == seenGen) {
                    if (++spin < 128) {
                        Thread.onSpinWait();
                    } else {
                        LockSupport.park();
                        spin = 0;
                    }
                }
            }
            seenGen = gen;
            int threads = activeThreads;
            if (workerId < threads) {
                RangeTask task = activeTask;
                int total = activeTotal;
                if (task != null) {
                    int end0 = activeEnd0;
                    int rem = total - end0;
                    int wCount = threads - 1;
                    int wi = workerId - 1;
                    int start = end0 + (int) (((long) rem * wi) / wCount);
                    int end = (workerId == threads - 1) ? total : end0 + (int) (((long) rem * (wi + 1)) / wCount);
                    try {
                        task.run(workerId, start, end);
                    } finally {
                        REMAINING.decrementAndGet();
                    }
                } else {
                    REMAINING.decrementAndGet();
                }
            }
        }
    }
}
