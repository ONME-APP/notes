## Java 코드가 커널까지 가는 과정

![Java 코드가 커널까지 가는 과정](images/img_19.png)

### 1. 컴파일: javac

javac는 Java 소스 파일을 읽어서, JVM에서 실행되는 클래스 파일(.class)로 컴파일한다. 클래스 파일에는 CPU가 직접 실행하는 기계어가 아니라 JVM이 실행하는 명령어인 바이트코드가 들어 있다. 이 단계는 실행 전에 한 번 일어난다.

### 2. 실행 시작: java

java 명령은 JVM을 시작하고, 지정한 클래스를 로드하고, 그 클래스의 main() 메서드를 호출해서 애플리케이션을 시작한다.

### 3. 클래스 준비: 로딩, 링킹, 초기화

JVM은 클래스를 동적으로 로드하고, 링크하고, 초기화한다.

- 로딩: 이름으로 클래스의 바이너리 표현(.class)을 찾는 과정
- 링킹: 로드한 클래스를 JVM의 실행 상태에 결합하는 과정
- 초기화: 클래스 초기화 메서드(<clinit>)를 실행하는 과정

### 4. 바이트코드 실행: 인터프리터와 JIT

JVM 명세는 추상 기계를 정의할 뿐 특정 구현을 설명하지 않으며, 바이트코드를 기계어로 번역하는 것 같은 최적화는 구현자의 재량에 맡긴다. 그래서 바이트코드를 어떻게 실행할지는 JVM 구현마다 다르다.
HotSpot JVM은 바이트코드를 인터프리터로 실행하면서, 실행 중에 네이티브 코드(기계어)로 컴파일하기도 한다(JIT). java 명령의 -Xint 옵션이 "네이티브 코드로의 컴파일을 끄고 모든 바이트코드를 인터프리터로 실행한다"고 설명하는 것이 그 근거다. JIT로 컴파일된 코드는 코드 캐시에 보관된다(-XX:ReservedCodeCacheSize).

여기서 "네이티브 코드"는 CPU가 직접 실행하는 기계어를 뜻하며, 메서드에 붙는 native 수식어와는 다른 개념이다. JIT는 평범한 Java 메서드의 바이트코드를 실행 중에 기계어로 컴파일하는 것이지, 메서드에 native 수식어를 붙이는 것이 아니다.

| | JIT 컴파일 | native 메서드 |
|---|---|---|
| 원래 무엇이었나 | 평범한 Java 메서드 (바이트코드) | Java에는 선언만 있고, 구현은 C 함수 |
| 기계어는 누가 만드나 | JVM이 실행 중에 바이트코드를 변환 | C 컴파일러가 미리 컴파일 |
| 소스에 native 수식어 | 없음 | 있음 |

### 5. native 메서드와 JNI

Java 언어 명세는 "메서드는 플랫폼에 의존하는 native 코드로 구현될 수 있다"고 정의한다. native는 public, static처럼 메서드에 붙는 수식어다.
JVM 명세는 native 메서드를 "Java가 아닌 언어로 작성된 메서드"로 정의하고, native 메서드를 구현하는 함수를 실행할 수 있도록 JVM에 통합하는 과정을 바인딩이라고 부른다.

JNI(Java Native Interface)는 JVM 안에서 실행되는 Java 코드가 C, C++, 어셈블리 같은 다른 언어로 작성된 라이브러리와 상호작용하게 해주는 네이티브 프로그래밍 인터페이스다. JNI 명세는 다음 규칙을 정한다.

- native 메서드의 구현은 System.loadLibrary로 불러온다.
- C 함수 이름은 Java_ + 클래스 이름 + _ + 메서드 이름으로 정하고, VM은 이 규칙으로 Java의 native 메서드 호출을 네이티브 라이브러리의 구현에 연결한다.
- C 함수의 첫 번째 인자는 JNI 인터페이스 포인터(JNIEnv*)이고, 두 번째 인자는 static 메서드면 클래스, 아니면 객체다.

JNI 명세의 예시는 다음과 같다.

```java
package p.q.r;
class A {
    native double f(int i, String s);
}
```

```c
jdouble Java_p_q_r_A_f__ILjava_lang_String_2(JNIEnv *env, jobject obj, jint i, jstring s)
```

정리하면 native 메서드는 Java에서 부르는 출구이고, JNI는 그 출구와 C 함수를 연결하는 규칙이며, 실제 일은 C 함수가 한다. 소켓 읽기처럼 OS 기능이 필요하면 이 C 함수가 시스템 콜을 호출한다.

JDK에도 native 메서드가 실제로 있다. JDK 21에서 javap -p로 확인하면 다음 메서드에 native 수식어가 붙어 있다.

- java.lang.Object: hashCode(), notify()
- sun.nio.ch.IOUtil: configureBlocking(FileDescriptor, boolean)
- sun.nio.ch.SocketDispatcher: read0(FileDescriptor, long, int), write0(FileDescriptor, long, int)

IOUtil.configureBlocking과 SocketDispatcher.read0은 실험에서 strace에 찍힌 fcntl과 read에 대응하는 것으로 보인다. 다만 conn.read()에서 read0()까지 이어지는 호출 경로와, 각 C 구현이 실제로 어떤 시스템 콜을 부르는지는 JDK 소스로 확인하지 않았다.

### 6. 시스템 콜: strace로 확인한 내용

어떤 언어든 커널 기능을 쓰려면 시스템 콜을 거쳐야 한다. Linux에서 strace로 실험 코드(Blocking.java)가 호출한 시스템 콜을 기록하면, Java 코드가 다음 시스템 콜로 이어지는 것이 보인다.

| Java 코드 | 시스템 콜 |
|---|---|
| ServerSocketChannel.open() | socket(AF_INET, SOCK_STREAM, ...) |
| server.bind(주소, 100) | bind(fd, ...) → listen(fd, 100) |
| server.accept() | accept(fd, ...) |
| conn.configureBlocking(false) | fcntl(fd, F_SETFL, O_NONBLOCK) |
| conn.read(buf) | read(fd, ...) |

논블로킹 모드에서 커널은 read()에 -1과 EAGAIN을 돌려줬지만, Java 코드에는 0이 반환됐다. JDK가 커널의 결과를 Java API의 반환 규칙에 맞게 바꿔서 돌려준다.
블로킹 모드에서는 read()가 `<unfinished ...>` 상태로 커널 안에 머물러 있다가, 3초 뒤 다른 스레드가 write(fd, "hello")를 호출하자 `<... read resumed>`로 5바이트를 반환했다.

실험 코드: [Blocking.java](../05-실험실/Blocking.java) · 블로킹 실험은 [003-블로킹&논블로킹](003-블로킹&논블로킹.md) 참고

### 참조

- javac: https://docs.oracle.com/en/java/javase/21/docs/specs/man/javac.html
- java (-Xint, -XX:ReservedCodeCacheSize): https://docs.oracle.com/en/java/javase/21/docs/specs/man/java.html
- JVM 명세 2장 (추상 기계, 2.5.6 Native Method Stacks): https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-2.html
- JVM 명세 5장 (로딩·링킹·초기화, 5.6 Binding Native Method Implementations): https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-5.html
- Java 언어 명세 8장 (native 수식어): https://docs.oracle.com/javase/specs/jls/se21/html/jls-8.html
- JNI 명세 1장 (JNI 정의): https://docs.oracle.com/en/java/javase/21/docs/specs/jni/intro.html
- JNI 명세 2장 (loadLibrary, 이름 규칙, 인자, 예시): https://docs.oracle.com/en/java/javase/25/docs/specs/jni/design.html
- read(2): https://man7.org/linux/man-pages/man2/read.2.html
