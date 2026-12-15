## Java 코드가 커널까지 가는 과정

### 개념

![Java 코드가 커널까지 가는 과정](images/img_19.png)

JVM은 명령어 집합을 갖고 실행 중에 여러 메모리 영역을 다루는 추상 컴퓨터다. JVM은 Java 언어를 모르고 class 파일 형식만 알며, Java 플랫폼이 하드웨어와 운영체제에 독립적인 것은 JVM 덕분이다. 같은 class 파일이 Linux, macOS, Windows에서 그대로 실행되고, OS마다 다른 부분은 각 OS용 JVM과 JDK가 맡는다.

javac는 Java 소스 파일을 JVM에서 실행되는 class 파일로 컴파일한다. class 파일에는 CPU가 직접 실행하는 기계어가 아니라 JVM이 실행하는 바이트코드가 들어 있다.
java 명령은 JVM을 시작하고, 지정한 클래스를 로드하고, main()을 호출한다. 클래스는 처음 쓰일 때 로딩(class 파일 찾기), 링킹(실행 상태에 결합), 초기화(<clinit> 실행)를 거친다.

바이트코드를 어떻게 실행할지는 JVM 명세가 정하지 않고 구현에 맡긴다. HotSpot JVM은 바이트코드를 인터프리터로 실행하면서, 실행 중에 네이티브 코드(기계어)로 컴파일하기도 한다(JIT). 여기서 네이티브 코드는 기계어를 뜻하며, 메서드에 붙는 native 수식어와는 다른 개념이다.

OS 기능이 필요한 부분은 native 메서드를 거친다. native 메서드는 Java에는 선언만 있고 구현은 C 같은 다른 언어로 작성된 메서드다. JVM은 JNI(Java Native Interface) 규칙에 따라 native 메서드와 짝이 되는 C 함수를 찾아 연결하고(바인딩), 그 C 함수가 커널의 시스템 콜을 호출한다. JNI는 C 코드 자체가 아니라 Java와 네이티브 코드가 서로 호출하는 방법을 정한 규칙이다.

정리하면, Java 코드 → (인터프리터 또는 JIT로 실행) → native 메서드 → JNI로 연결된 C 함수 → 시스템 콜 → 커널 순서로 내려간다. 어떤 언어든 커널 기능을 쓰려면 시스템 콜을 거쳐야 한다.

### 왜 C 코드를 거치는가

![왜 C 코드를 거치는가](images/img_22.png)

바이트코드에는 시스템 콜을 부르는 명령이 없다. JVM은 하드웨어와 운영체제에 독립적이도록 설계되었기 때문에, OS에 묶인 동작을 바이트코드만으로는 표현할 수 없다. 그래서 OS 기능이 필요하면 native 메서드로 바이트코드 밖으로 나간다.

native 메서드가 바인딩되는 대상은 C 라이브러리의 read() 같은 함수가 아니라 JDK가 직접 작성한 C 함수다. JNI 명세에 따르면 native 메서드와 연결되는 C 함수는 첫 번째 인자로 JNI 인터페이스 포인터(JNIEnv*)를, 두 번째 인자로 클래스나 객체를 받아야 하므로, read(int fd, void *buf, size_t count) 모양의 함수를 그대로 연결할 수 없다. JDK의 C 함수가 Java 값을 C 값으로 바꾼 뒤 C 라이브러리의 시스템 콜 래퍼를 호출하고, 이 래퍼가 시스템 콜 명령을 실행해 커널로 들어간다.

CPU에게 C가 꼭 필요한 것은 아니다. CPU는 기계어만 실행하고, C는 그 기계어를 만들기 편한 언어일 뿐이다. 그런데 시스템 콜을 부르는 방식은 아키텍처마다 다르다. x86-64는 syscall 명령과 eax 레지스터를, arm64는 svc #0 명령과 w8 레지스터를 쓴다. 여기에 OS마다 시스템 콜 번호와 방식도 다르다. 이를 기계어로 직접 다루면 OS와 CPU 조합마다 따로 만들어야 하지만, C로 작성하면 같은 코드를 플랫폼마다 컴파일하고 시스템 콜 세부는 각 OS의 C 라이브러리에 맡길 수 있다. JNI 자체도 C 인터페이스(jni.h, JNIEnv*, jint)로 정의되어 있다.

정리하면, 바이트코드에는 시스템 콜 명령이 없어서 native 메서드로 밖으로 나가고, JDK의 C 코드가 C 라이브러리를 빌려 시스템 콜을 호출한다. JDK의 C 함수가 실제로 C 라이브러리의 read()를 호출하는지는 JDK 소스로 확인하지 않았다.

### 실험

Blocking.java를 Linux에서 strace로 실행해, Java 코드가 호출한 시스템 콜을 기록했다.

| Java 코드 | 시스템 콜 |
|---|---|
| ServerSocketChannel.open() | socket(AF_INET, SOCK_STREAM, ...) |
| server.bind(주소, 100) | bind(fd, ...) → listen(fd, 100) |
| server.accept() | accept(fd, ...) |
| conn.configureBlocking(false) | fcntl(fd, F_SETFL, O_NONBLOCK) |
| conn.read(buf) | read(fd, ...) |

논블로킹 모드에서 커널은 read()에 -1과 EAGAIN을 돌려줬지만, Java 코드에는 0이 반환됐다. JDK가 커널의 결과를 Java API의 반환 규칙에 맞게 바꿔서 돌려준다.
블로킹 모드에서는 read()가 `<unfinished ...>` 상태로 커널 안에 머물다가, 3초 뒤 다른 스레드가 write(fd, "hello")를 호출하자 `<... read resumed>`로 5바이트를 반환했다.

javap -p로 확인하면 JDK 안에도 native 메서드가 있다. JDK 21과 JDK 25.0.2 모두 sun.nio.ch.IOUtil.configureBlocking(FileDescriptor, boolean)과 sun.nio.ch.SocketDispatcher.read0(FileDescriptor, long, int)에 native 수식어가 붙어 있으며, strace에 찍힌 fcntl과 read에 대응하는 것으로 보인다. 다만 conn.read()에서 read0()까지의 호출 경로와 C 구현의 내용은 확인하지 않았다.
OpenJDK 최신 소스(master)에서는 configureBlocking(FileDescriptor, boolean)이 일반 Java 메서드로 바뀌었고, 내부에서 configureBlocking(int, boolean) native 메서드를 호출한다. 버전에 따라 내부 구조는 달라도 OS 기능은 native 메서드를 거친다는 점은 같다.

java -version 출력의 "mixed mode"는 인터프리터와 JIT를 함께 쓰는 기본 실행 모드를 뜻한다. java -Xint -version으로 실행하면 "interpreted mode"로 바뀐다.

실험 코드: [Blocking.java](../05-실험실/Blocking.java)

### 참조

- JVM 명세 1장 (JVM의 역할): https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-1.html
- JVM 명세 2장 (추상 기계, 2.5.6 Native Method Stacks): https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-2.html
- JVM 명세 5장 (로딩·링킹·초기화, 5.6 Binding Native Method Implementations): https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-5.html
- Java 언어 명세 8장 (native 수식어): https://docs.oracle.com/javase/specs/jls/se21/html/jls-8.html
- javac: https://docs.oracle.com/en/java/javase/21/docs/specs/man/javac.html
- java (-Xint): https://docs.oracle.com/en/java/javase/21/docs/specs/man/java.html
- JNI 명세: https://docs.oracle.com/en/java/javase/25/docs/specs/jni/design.html
- OpenJDK 소스 Object.java: https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/java/lang/Object.java
- OpenJDK 소스 IOUtil.java: https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/sun/nio/ch/IOUtil.java
- syscall(2) (아키텍처별 시스템 콜 호출 방식): https://www.man7.org/linux/man-pages/man2/syscall.2.html
- read(2): https://man7.org/linux/man-pages/man2/read.2.html
