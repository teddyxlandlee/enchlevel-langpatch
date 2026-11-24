package xland.mcmod.enchlevellangpatch.test;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.random.RandomGenerator;

/**
 * Micro-benchmarks for {@code ChineseExchange}.
 *
 * <p>These are not correctness tests: they only print timings and are meant to
 * be run manually. All inputs are pre-generated so random number generation is
 * not part of the measured code.</p>
 */
public final class ChineseExchangeBenchmarkTest {
    /**
     * Must match {@code ChineseExchange.NORMAL}.
     */
    private static final int NORMAL = 0;

    /**
     * {@code ChineseExchange} bypasses the cache below this value.
     */
    private static final int CACHE_THRESHOLD = 256;

    private static final int WARMUP_ROUNDS = 5;
    private static final int MEASURE_ROUNDS = 5;
    private static final int ITERATIONS = 1_000_000;

    private static final int[] THREAD_COUNTS = {2, 4, 8};
    private static final int CONCURRENT_WARMUP_ROUNDS = 3;
    private static final int CONCURRENT_MEASURE_ROUNDS = 5;
    private static final int CONCURRENT_ITERATIONS = 250_000;

    /**
     * Number of item slots rendered in one frame.
     */
    private static final int FRAME_WIDTH = 64;

    /**
     * Number of distinct levels used by every frame. Consecutive frames touch
     * the same hot set (possibly in a different order), so the same values are
     * requested over and over again.
     */
    private static final int HOT_VALUE_COUNT = 16;

    /**
     * A tooltip usually has a handful of lines, each rendered once per frame.
     * With one value per line, this profile only hits if entries survive from
     * one frame to the next (there is no repetition inside a frame).
     */
    private static final int TOOLTIP_LINE_COUNT = 8;

    private static final MethodHandle CACHELESS = lookup("numberToChineseCacheless");
    private static final MethodHandle CACHED = lookup("numberToChinese");

    private static final int[] DISTINCT_INPUTS =
            createDistinctInputs(ITERATIONS, 0x12345678L);
    private static final int[] FRAME_INPUTS =
            createFrameInputs(ITERATIONS, FRAME_WIDTH, HOT_VALUE_COUNT, 0x0BADF00DL);
    private static final int[] TOOLTIP_INPUTS =
            createFrameInputs(
                    ITERATIONS,
                    TOOLTIP_LINE_COUNT,
                    TOOLTIP_LINE_COUNT,
                    0x7A110BEEL
            );
    private static final int[] CONCURRENT_FRAME_INPUTS =
            createFrameInputs(
                    CONCURRENT_ITERATIONS,
                    FRAME_WIDTH,
                    HOT_VALUE_COUNT,
                    0x0BADF00DL
            );
    private static final int[] CONCURRENT_TOOLTIP_INPUTS =
            createFrameInputs(
                    CONCURRENT_ITERATIONS,
                    TOOLTIP_LINE_COUNT,
                    TOOLTIP_LINE_COUNT,
                    0x7A110BEEL
            );

    /**
     * Prevents dead-code elimination.
     */
    @SuppressWarnings("unused")
    private static volatile Object blackhole;

    @Test
    public void benchmarkCacheless() throws Throwable {
        runSequential("cacheless", CACHELESS, DISTINCT_INPUTS);
    }

    @Test
    public void benchmarkCachedMiss() throws Throwable {
        runSequential("cached / all distinct", CACHED, DISTINCT_INPUTS);
    }

    @Test
    public void benchmarkCachedFrameReuse() throws Throwable {
        runSequential("cached / frame reuse", CACHED, FRAME_INPUTS);
    }

    @Test
    public void benchmarkCachedTooltip() throws Throwable {
        runSequential("cached / tooltip lines", CACHED, TOOLTIP_INPUTS);
    }

    @Test
    public void benchmarkConcurrentCacheless() throws Throwable {
        runConcurrent("cacheless", CACHELESS,
                ChineseExchangeBenchmarkTest::createConcurrentDistinctInputs);
    }

    @Test
    public void benchmarkConcurrentCachedMiss() throws Throwable {
        runConcurrent("cached / all distinct", CACHED,
                ChineseExchangeBenchmarkTest::createConcurrentDistinctInputs);
    }

    @Test
    public void benchmarkConcurrentCachedFrameReuse() throws Throwable {
        runConcurrent("cached / frame reuse", CACHED,
                ChineseExchangeBenchmarkTest::createConcurrentFrameInputs);
    }

    @Test
    public void benchmarkConcurrentCachedTooltip() throws Throwable {
        runConcurrent("cached / tooltip lines", CACHED,
                ChineseExchangeBenchmarkTest::createConcurrentTooltipInputs);
    }

    private static MethodHandle lookup(String methodName) {
        try {
            Method method = Class.forName(
                    "xland.mcmod.enchlevellangpatch.impl.ChineseExchange"
            ).getDeclaredMethod(methodName, int.class, int.class);
            method.setAccessible(true);
            return MethodHandles.lookup().unreflect(method);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void runSequential(
            String label,
            MethodHandle handle,
            int[] inputs
    ) throws Throwable {
        measure(
                label + " (sequential)",
                inputs.length,
                WARMUP_ROUNDS,
                MEASURE_ROUNDS,
                () -> blackhole = runIterations(handle, inputs)
        );
    }

    private static void runConcurrent(
            String label,
            MethodHandle handle,
            IntFunction<int[][]> inputsFactory
    ) throws Throwable {
        for (int threadCount : THREAD_COUNTS) {
            int[][] inputs = inputsFactory.apply(threadCount);
            ExecutorService executor = Executors.newFixedThreadPool(threadCount);

            try {
                measure(
                        label + " (concurrent, threads=" + threadCount + ")",
                        (long) threadCount * CONCURRENT_ITERATIONS,
                        CONCURRENT_WARMUP_ROUNDS,
                        CONCURRENT_MEASURE_ROUNDS,
                        () -> runConcurrentRound(handle, inputs, executor)
                );
            } finally {
                executor.shutdown();
            }
        }
    }

    private static String runIterations(MethodHandle handle, int[] inputs)
            throws Throwable {
        String result = null;

        for (int input : inputs) {
            result = (String) handle.invokeExact(input, NORMAL);
        }

        return result;
    }

    private static void runConcurrentRound(
            MethodHandle handle,
            int[][] inputs,
            ExecutorService executor
    ) throws Throwable {
        int threadCount = inputs.length;

        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);

        String[] results = new String[threadCount];
        List<Future<?>> futures = new ArrayList<>(threadCount);

        for (int thread = 0; thread < threadCount; thread++) {
            final int threadIndex = thread;

            futures.add(executor.submit(() -> {
                ready.countDown();

                try {
                    start.await();
                    results[threadIndex] = runIterations(
                            handle, inputs[threadIndex]
                    );
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                } catch (Throwable e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        // Wait until every worker is ready, then let them run.
        ready.await();
        start.countDown();

        for (Future<?> future : futures) {
            future.get();
        }

        // Keep all worker results observable.
        blackhole = results;
    }

    private static void measure(
            String label,
            long operationsPerRound,
            int warmupRounds,
            int measureRounds,
            MeasuredAction action
    ) throws Throwable {
        System.out.printf("%n=== %s ===%n", label);
        System.out.printf("Operations per round: %,d%n", operationsPerRound);

        for (int i = 0; i < warmupRounds; i++) {
            action.run();
        }

        long totalNanos = 0;

        for (int i = 0; i < measureRounds; i++) {
            long start = System.nanoTime();

            action.run();

            long elapsed = System.nanoTime() - start;
            totalNanos += elapsed;

            System.out.printf(
                    "Round %d: %.2f ns/op%n",
                    i + 1,
                    (double) elapsed / operationsPerRound
            );
        }

        System.out.printf(
                "Average: %.2f ns/op%n",
                (double) totalNanos / (operationsPerRound * measureRounds)
        );
    }

    private static int[][] createConcurrentDistinctInputs(int threadCount) {
        int total = threadCount * CONCURRENT_ITERATIONS;
        int[] all = createDistinctInputs(total, 0x5DEECE66DL);

        int[][] inputs = new int[threadCount][CONCURRENT_ITERATIONS];

        for (int thread = 0; thread < threadCount; thread++) {
            System.arraycopy(
                    all,
                    thread * CONCURRENT_ITERATIONS,
                    inputs[thread],
                    0,
                    CONCURRENT_ITERATIONS
            );
        }

        return inputs;
    }

    private static int[][] createConcurrentFrameInputs(int threadCount) {
        return createConcurrentSharedInputs(threadCount, CONCURRENT_FRAME_INPUTS);
    }

    private static int[][] createConcurrentTooltipInputs(int threadCount) {
        return createConcurrentSharedInputs(threadCount, CONCURRENT_TOOLTIP_INPUTS);
    }

    private static int[][] createConcurrentSharedInputs(
            int threadCount,
            int[] sharedInputs
    ) {
        int[][] inputs = new int[threadCount][];

        // All threads share the same hot working set.
        Arrays.fill(inputs, sharedInputs);

        return inputs;
    }

    /**
     * Creates {@code size} distinct values, all at or above
     * {@link #CACHE_THRESHOLD}, in random order.
     */
    private static int[] createDistinctInputs(int size, long seed) {
        if (size <= 0) {
            return new int[0];
        }

        int[] inputs = new int[size];
        long span = (long) Integer.MAX_VALUE - CACHE_THRESHOLD;

        for (int i = 0; i < size; i++) {
            inputs[i] = (int) (CACHE_THRESHOLD + span * i / size);
        }

        shuffle(inputs, new SplittableRandom(seed));

        return inputs;
    }

    /**
     * Creates a frame-based access pattern: every frame visits the same small
     * set of hot values, rotating their order from frame to frame. When
     * {@code frameWidth > hotValueCount}, each value appears several times per
     * frame; when they are equal, entries must survive from one frame to the
     * next to be reused.
     */
    private static int[] createFrameInputs(
            int size,
            int frameWidth,
            int hotValueCount,
            long seed
    ) {
        int[] hotValues = createDistinctInputs(hotValueCount, seed);
        int[] inputs = new int[size];

        for (int i = 0; i < size; i++) {
            int frame = i / frameWidth;
            int slot = i % frameWidth;
            inputs[i] = hotValues[(slot + frame) % hotValueCount];
        }

        return inputs;
    }

    private static void shuffle(int[] values, RandomGenerator random) {
        for (int i = values.length; i > 1; i--) {
            int j = random.nextInt(i);

            int tmp = values[i - 1];
            values[i - 1] = values[j];
            values[j] = tmp;
        }
    }

    @FunctionalInterface
    private interface MeasuredAction {
        void run() throws Throwable;
    }
}
