import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;

public class Blocking {
    public static void main(String[] args) throws Exception {
        boolean nonblocking = args.length > 0 && args[0].equals("nonblock");

        // 1. 리스닝 소켓: socket + bind + listen
        ServerSocketChannel server = ServerSocketChannel.open();
        server.bind(new InetSocketAddress("127.0.0.1", 18083), 100);

        // 2. 클라이언트 접속 + 서버 쪽 accept
        SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", 18083));
        SocketChannel conn = server.accept();

        if(nonblocking) {
            conn.configureBlocking(false);
            System.out.println("[논블로킹 모드] 아무도 데이터를 안보낸 상태에서 read() 호출");
        } else {
            System.out.println("[블로킹 모드] 아무도 데이터를 안 보낸 상태에서 read() 호출");
            System.out.println(" -> 3초 뒤 다른 스레드가 hello를 보냄");
            new Thread(() -> {
                try {
                    Thread.sleep(3000);
                    client.write(ByteBuffer.wrap("hello".getBytes(StandardCharsets.UTF_8)));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }).start();
        }

        ByteBuffer buf = ByteBuffer.allocate(16);
        long start = System.nanoTime();
        int n = conn.read(buf);
        double sec = (System.nanoTime() - start) / 1_000_000_000.0;

        if(n > 0) {
            String text = new String(buf.array(), 0, n, StandardCharsets.UTF_8);
            System.out.printf("  read() 반환: %d바이트 \"%s\" (%.3f초 걸림)%n", n, text, sec);
        } else {
            System.out.printf("  read() 반환: %d (%.3f초 걸림)%n", n, sec);
        }

        conn.close();
        client.close();
        server.close();
    }
}