import java.util.concurrent.*;

public class ThreadPoolDemo {

    public static void main(String[] args) throws Exception {
        System.out.println("== 1. 예전 설정: core 2, max 4, 대기열 3 ==");
        run(new ThreadPoolExecutor(2, 4, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(3)), 8);

        System.out.println();
        System.out.println("== 2. 지금 설정: core 4, max 4, 대기열 6 ==");
        run(new ThreadPoolExecutor(4, 4, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(6)), 11);

        System.out.println();
        System.out.println("== 3. offer와 put (용량 1인 큐) ==");
        BlockingQueue<String> queue = new LinkedBlockingQueue<>(1);
        System.out.println("offer(A) = " + queue.offer("A"));
        System.out.println("offer(B) = " + queue.offer("B") + "  <- 꽉 차서 바로 false");
        long start = System.nanoTime();
        Thread taker = new Thread(() -> {
            try { Thread.sleep(1000); System.out.println("1초 뒤 take() = " + queue.take()); } catch (InterruptedException ignored) { }
        });
        taker.start();
        queue.put("C");
        System.out.printf("put(C) 반환까지 %.1f초  <- 자리가 날 때까지 기다림%n", (System.nanoTime() - start) / 1e9);
        taker.join();
    }

    private static void run(ThreadPoolExecutor pool, int tasks) throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        for (int i = 1; i <= tasks; i++) {
            try {
                pool.execute(() -> {
                    try { release.await(); } catch (InterruptedException ignored) { }
                });
                Thread.sleep(50);
                System.out.printf("작업 %2d 등록 -> 스레드 %d개, 대기열 %d개%n", i, pool.getPoolSize(), pool.getQueue().size());
            } catch (RejectedExecutionException e) {
                System.out.printf("작업 %2d 거절 (RejectedExecutionException)%n", i);
            }
        }
        System.out.println("큐 클래스: " + pool.getQueue().getClass().getSimpleName());
        release.countDown();
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);
    }
}
