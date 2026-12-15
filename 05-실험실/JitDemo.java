public class JitDemo {
    static long work(long n) {
        long sum = 0;
        for (long i = 0; i < n; i++) {
            sum += i % 7;
        }
        return sum;
    }

    public static void main(String[] args) {
        for (int round = 1; round <= 5; round++) {
            long start = System.nanoTime();
            long result = work(200_000_000L);
            long ms = (System.nanoTime() - start) / 1_000_000;
            System.out.printf("round %d: %d ms (result=%d)%n", round, ms, result);
        }
    }
}
