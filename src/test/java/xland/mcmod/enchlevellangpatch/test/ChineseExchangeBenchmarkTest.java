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
import java.util.random.RandomGenerator;

public class ChineseExchangeBenchmarkTest {
    private static final int NORMAL = 0;

    private static final int DATA_SIZE = 4096;
    private static final int DATA_CACHED_SIZE = DATA_SIZE * 4;
    private static final int WARMUP_ROUNDS = 5;
    private static final int MEASURE_ROUNDS = 5;
    private static final int ITERATIONS = 1_000_000;

    private static final MethodHandle CACHELESS;
    private static final MethodHandle CACHED;

    @SuppressWarnings("unused")
    private static volatile String blackhole;

    static {
        try {
            Class<?> clazz = Class.forName(
                    "xland.mcmod.enchlevellangpatch.impl.ChineseExchange"
            );

            Method method = clazz.getDeclaredMethod(
                    "numberToChineseCacheless", int.class, int.class
            );
            method.setAccessible(true);
            CACHELESS = MethodHandles.lookup().unreflect(method);

            method = clazz.getDeclaredMethod(
                    "numberToChinese", int.class, int.class
            );
            method.setAccessible(true);
            CACHED = MethodHandles.lookup().unreflect(method);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Pre-generated inputs to avoid including random number generation
     * in the benchmark.
     * <p>
     * All values are >= 256, bypassing ValueTableHolder's range.
     */
    private static final int[] INPUTS = createInputs();

    private static int[] createInputs() {
        int[] inputs = new int[DATA_SIZE];
        RandomGenerator.SplittableGenerator random = new SplittableRandom(0x12345678L);

        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = random.nextInt(256, Integer.MAX_VALUE);
        }

        return inputs;
    }

    private static final int[] INPUTS_CACHED = createInputsCached();

    private static int[] createInputsCached() {
        int[] cachedInputs = Arrays.copyOf(INPUTS, DATA_CACHED_SIZE);
        for (int i = INPUTS.length; i < DATA_CACHED_SIZE; i++) {
            int sourceIndex = i & 15;
            cachedInputs[i] = INPUTS[sourceIndex];
        }
        // shuffle
        RandomGenerator.SplittableGenerator random = new SplittableRandom(0x1145141919810L);
        for (int i = cachedInputs.length; i > 1; i--) {
            swap(cachedInputs, i - 1, random.nextInt(i));
        }
        return cachedInputs;
    }

    private static void swap(int[] arr, int i, int j) {
        int x = arr[i];
        arr[i] = arr[j];
        arr[j] = x;
    }

    private static final int MISS_DATA_SIZE = 65536;
    private static final int[] INPUTS_MISS = createMissInputs();

    private static int[] createMissInputs() {
        int[] inputs = new int[MISS_DATA_SIZE];

        long span = (long) Integer.MAX_VALUE - 256;

        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = (int) (256L + span * i / (inputs.length - 1));
        }

        // Shuffle
        SplittableRandom random = new SplittableRandom(0x987654321L);
        for (int i = inputs.length; i > 1; i--) {
            swap(inputs, i - 1, random.nextInt(i));
        }

        return inputs;
    }

    private static void printConfigurations(String variant) {
        System.out.printf("ChineseExchange %s benchmark%n", variant);
        System.out.println("Iterations per round: " + ITERATIONS);
        System.out.println("Measurement rounds: " + MEASURE_ROUNDS);
    }

    @Test
    public void benchmarkCacheless() throws Throwable {
        benchmarkImpl(CACHELESS, "cacheless", INPUTS_MISS);
    }

    @Test
    public void benchmarkCached() throws Throwable {
        benchmarkImpl(CACHED, "cached", INPUTS_CACHED);
    }

    @Test
    public void benchmarkMiss() throws Throwable {
        benchmarkImpl(CACHED, "miss", INPUTS_MISS);
    }

    private static void benchmarkImpl(MethodHandle benchmark, String variant, int[] inputs) throws Throwable {
        System.out.printf("Running %s benchmark%n", variant);

        // Warmup
        for (int i = 0; i < WARMUP_ROUNDS; i++) {
            runBenchmark(benchmark, inputs);
        }

        printConfigurations(variant);

        long totalTime = 0;
        // Measurement
        for (int i = 0; i < MEASURE_ROUNDS; i++) {
            long start = System.nanoTime();

            runBenchmark(benchmark, inputs);

            long elapsed = System.nanoTime() - start;
            totalTime += elapsed;

            double nsPerOp = (double) elapsed / ITERATIONS;

            System.out.printf(
                    "Round %d: %.2f ns/op%n",
                    i + 1,
                    nsPerOp
            );
        }

        System.out.printf(
                "Average: %.2f ns/op%n",
                (double) totalTime / (MEASURE_ROUNDS * ITERATIONS)
        );
    }

    private static void runBenchmark(MethodHandle handle, int[] inputs) throws Throwable {
        String result = null;

        for (int i = 0; i < ITERATIONS; i++) {
            int num = inputs[i & (inputs.length - 1)];

            result = (String) handle.invokeExact(num, NORMAL);
        }

        // Prevent dead-code elimination.
        blackhole = result;
    }

    // concurrent
    private static final int[] THREAD_COUNTS = {2, 4, 8};

    private static final int CONCURRENT_WARMUP_ROUNDS = 3;
    private static final int CONCURRENT_MEASURE_ROUNDS = 5;
    private static final int CONCURRENT_ITERATIONS = 250_000;

    @Test
    public void benchmarkConcurrentCacheless() throws Throwable {
        benchmarkConcurrent(CACHELESS, "cacheless", false);
    }

    @Test
    public void benchmarkConcurrentMiss() throws Throwable {
        benchmarkConcurrent(CACHED, "miss", true);
    }

    @Test
    public void benchmarkConcurrentCached() throws Throwable {
        benchmarkConcurrent(CACHED, "cached", false);
    }

    private static int[][] createConcurrentMissInputs(int threadCount) {
        int[][] inputs = new int[threadCount][MISS_DATA_SIZE];

        long totalSize = (long) threadCount * MISS_DATA_SIZE;
        long span = (long) Integer.MAX_VALUE - 256;

        for (int thread = 0; thread < threadCount; thread++) {
            for (int i = 0; i < MISS_DATA_SIZE; i++) {
                long ordinal = (long) thread * MISS_DATA_SIZE + i;

                inputs[thread][i] = (int) (
                        256L + span * ordinal / totalSize
                );
            }
        }

        return inputs;
    }

    private static int[][] createConcurrentCachedInputs(int threadCount) {
        int[][] inputs = new int[threadCount][];

        // All threads share the same cached working set.
        Arrays.fill(inputs, INPUTS_CACHED);

        return inputs;
    }

    private static void benchmarkConcurrent(
            MethodHandle benchmark,
            String variant,
            boolean miss
    ) throws Throwable {
        System.out.printf("Running concurrent %s benchmark%n", variant);

        for (int threadCount : THREAD_COUNTS) {
            int[][] inputs = miss
                    ? createConcurrentMissInputs(threadCount)
                    : "cached".equals(variant)
                    ? createConcurrentCachedInputs(threadCount)
                    : createConcurrentMissInputs(threadCount);

            System.out.printf("%nThreads: %d%n", threadCount);

            ExecutorService executor =
                    Executors.newFixedThreadPool(threadCount);

            try {
                // Warmup
                for (int i = 0; i < CONCURRENT_WARMUP_ROUNDS; i++) {
                    runConcurrentBenchmark(benchmark, inputs, executor);
                }

                long totalTime = 0;

                // Measurement
                for (int i = 0; i < CONCURRENT_MEASURE_ROUNDS; i++) {
                    long elapsed = runConcurrentBenchmark(
                            benchmark,
                            inputs,
                            executor
                    );

                    totalTime += elapsed;

                    double nsPerOp = (double) elapsed
                            / (threadCount * CONCURRENT_ITERATIONS);

                    System.out.printf(
                            "Round %d: %.2f ns/op%n",
                            i + 1,
                            nsPerOp
                    );
                }

                System.out.printf(
                        "Average: %.2f ns/op%n",
                        (double) totalTime
                                / (CONCURRENT_MEASURE_ROUNDS
                                * threadCount
                                * CONCURRENT_ITERATIONS)
                );
            } finally {
                executor.shutdown();
            }
        }
    }

    private static long runConcurrentBenchmark(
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

                    int[] threadInputs = inputs[threadIndex];
                    String result = null;

                    for (int i = 0; i < CONCURRENT_ITERATIONS; i++) {
                        int num = threadInputs[i & (threadInputs.length - 1)];
                        result = (String) handle.invokeExact(num, NORMAL);
                    }

                    results[threadIndex] = result;
                } catch (Throwable e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        // Wait until every worker is ready.
        ready.await();

        long startTime = System.nanoTime();
        start.countDown();

        // Wait for all workers to finish.
        for (Future<?> future : futures) {
            future.get();
        }

        long elapsed = System.nanoTime() - startTime;

        // Keep all worker results observable.
        blackhole = Arrays.toString(results);

        return elapsed;
    }
}