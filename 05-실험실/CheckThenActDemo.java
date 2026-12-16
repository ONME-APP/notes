import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class CheckThenActDemo {

    static final int CAPACITY = 10;
    static final int THREADS = 100;

    public static void main(String[] args) throws Exception {
        System.out.println("== 1. 확인하고 차지하기 (check-then-act) ==");
        AtomicInteger unsafe = new AtomicInteger();
        int unsafeAccepted = runConcurrently(() -> {
            if (unsafe.get() < CAPACITY) {   // 확인
                sleep(1);                    // 확인과 행동 사이에 걸리는 시간 (예: S3 업로드)
                unsafe.incrementAndGet();    // 행동
                return true;
            }
            return false;
        });
        System.out.println("정원 " + CAPACITY + ", 차지한 수 " + unsafeAccepted + ", 최종 값 " + unsafe.get());

        System.out.println();
        System.out.println("== 2. compareAndSet으로 확인과 차지를 한 번에 ==");
        AtomicInteger safe = new AtomicInteger();
        int safeAccepted = runConcurrently(() -> {
            while (true) {
                int current = safe.get();
                if (current >= CAPACITY) {
                    return false;
                }
                sleep(1);
                if (safe.compareAndSet(current, current + 1)) {   // 그사이 값이 바뀌었으면 실패하고 다시 확인
                    return true;
                }
            }
        });
        System.out.println("정원 " + CAPACITY + ", 차지한 수 " + safeAccepted + ", 최종 값 " + safe.get());

        System.out.println();
        System.out.println("== 3. 상태를 조건부로 바꾸고, 바꾼 쪽만 환불 ==");
        AtomicReference<String> status = new AtomicReference<>("PENDING");
        AtomicInteger refunds = new AtomicInteger();
        int changed = runConcurrently(() -> {
            // UPDATE try_on SET status='FAILED' WHERE id=? AND status='PENDING' 와 같은 의미
            if (status.compareAndSet("PENDING", "FAILED")) {
                refunds.incrementAndGet();
                return true;
            }
            return false;
        });
        System.out.println("실패 처리를 시도한 스레드 " + THREADS + "개, 상태를 바꾼 스레드 " + changed + "개, 환불 " + refunds.get() + "번");
    }

    static int runConcurrently(Callable<Boolean> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger accepted = new AtomicInteger();
        for (int i = 0; i < THREADS; i++) {
            pool.execute(() -> {
                try {
                    start.await();
                    if (task.call()) {
                        accepted.incrementAndGet();
                    }
                } catch (Exception ignored) {
                }
            });
        }
        start.countDown();
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        return accepted.get();
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
