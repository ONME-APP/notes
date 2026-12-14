## 요청 하나가 처리되는 과정

### 1. 연결 요청 (SYN)

![img_1.png](images/img_1.png)

앱이 서버에 연결하려고 SYN을 보내면 커널이 SYN+ACK로 응답한다. 아직 앱의 마지막 ACK를 받지 못한 반쯤 연결된 상태라서, 커널은 이 연결을 해시 테이블에 저장하고, 리스닝 소켓에는 개수(qlen)만 1 올린다.
이 단계는 커널이 혼자 처리하며, Tomcat은 연결이 있다는 사실조차 모른다.

### 2. 연결 완성 → accept 큐

![img_2.png](images/img_2.png)

앱이 ACK를 보내면 3-way handshake가 끝나고 연결이 완성된다. 커널은 완성된 연결을 accept 큐의 맨 뒤에 붙이는데, accept 큐는 SYN 대기와 달리 실제 연결 리스트다.  
이 큐의 최대 길이는 listen()에 넘긴 backlog로 정해지며, Tomcat에서는 acceptCount(기본값 100)이 쓰인다.  
단, backlog가 OS 설정 somaxconn보다 크면 그 값으로 잘린다.  


### 3. Acceptor가 연결을 꺼냄

![img_3.png](images/img_3.png)

Tomcat의 Acceptor 스레드가 accept()를 호출하면 커널이 accept 큐의 맨 앞 연결을 꺼내고, 이 앱 전용의 새 소켓(파일 디스크립터)을 만들어 돌려준다. 큐가 비어 있으면 Acceptor 스레드는 accept() 안에서 잠들었다가 새 연결이 들어오면 깨어난다. Tomcat은 동시에 들고 있는 연결이 maxConnections(8192개)에 도달하면 더 꺼내지 않고, 그때부터 accept 큐에 쌓인다.


### 4. Poller에 등록

![img_4.png](images/img_4.png)

Acceptor는 새 소켓을 논블로킹으로 설정한 뒤 Poller 스레드에 넘기고, 곧바로 다음 연결을 꺼내러 돌아간다.  
Poller는 이 소켓을 epoll의 관심목록에 등록해서 "이 소켓에 데이터가 오면 알려 달라"고 커널에 요청한다.  이 시점에는 연결만 되어 있을 뿐, 앱이 어떤 요청을 보낼지는 아직 모른다.  

### 5. 요청 데이터 도착

![img_5.png](images/img_5.png)

앱이 연결된 소켓으로 POST /api/v1/try-ons 요청 바이트를 보내면, 커널은 이를 해당 소켓의 수신 버퍼에 쌓아 둔다. 동시에 커널은 이 소켓을 epoll의 준비 목록에 올려서 읽을 데이터가 있다고 표시한다.  
여기까지도 커널이 처리하며, Tomcat 스레드는 아직 데이터를 읽지 않았다.

### 6. Poller가 워커에게 넘김

![img_6.png](images/img_6.png)

epoll_wait 에서 기다리던 Poller 스레드는 준비 목록에 소켓이 올라오면 깨어난다. Poller는 데이터가 도착한 소켓만 골라 워커 스레드 풀에 처리 작업을 넘긴다. 연결 수천 개를 Poller 몇 개가 감시하고 실제로 요청이 온 연결에만 워커를 붙이기 때문에, 연결이 8192개여도 워커는 200개로 충분하다.  
빈 워커가 없으면 작업은 대기열에서 기다린다.

### 7. 워커가 요청을 처리

![img_7.png](images/img_7.png)

워커 스레드는 read()로 수신 버퍼에서 요청 바이트를 가져와 HTTP를 파싱하고, Spring의 필터와 컨트롤러를 실행한다. 이 구간이 워커 스레드를 실제로 점유하는 유일한 구간이다.  
피팅을 동기로 처리하면 워커가 OpenAI 응답을 기다리며 12초 동안 묶이고, 워커 200개가 모두 묶이면 다른 요청은 6단계에서 계속 기다리게 된다.  

### 8. 응답 후 정리

![img_8.png](images/img_8.png)

워커가 write()로 응답을 커널의 송신 버퍼에 넘기면, 커널은 이를 앱으로 전송한다. 워커 스레드는 풀로 돌아가 다음 요청을 기다린다. 소켓은 바로 닫지 않고 Poller에게 돌아가는데, keep-alive 연결은 같은 연결로 다음 요청을 다시 보낼 수 있기 때문이다.  


## 근거

- 1~2단계: [listen(2)](https://man7.org/linux/man-pages/man2/listen.2.html) — backlog, SYN 대기 상한(tcp_max_syn_backlog), somaxconn
- 1~2단계: Linux 커널 `include/net/request_sock.h` — `qlen` 카운터, `rskq_accept_head/tail` 리스트
- 3단계: [accept(2)](https://man7.org/linux/man-pages/man2/accept.2.html), Tomcat 11 [Acceptor.java](https://github.com/apache/tomcat/blob/11.0.x/java/org/apache/tomcat/util/net/Acceptor.java) — `countUpOrAwaitConnection()` → `serverSocketAccept()`
- 4단계: Tomcat 11 [NioEndpoint.java](https://github.com/apache/tomcat/blob/11.0.x/java/org/apache/tomcat/util/net/NioEndpoint.java) — `configureBlocking(false)`, `poller.register()`
- 5~6단계: [epoll(7)](https://man7.org/linux/man-pages/man7/epoll.7.html), JDK `EPollSelectorImpl` — `EPoll.wait()`
- 3·6단계 설정값: [Tomcat 11 HTTP Connector](https://tomcat.apache.org/tomcat-11.0-doc/config/http.html) — acceptCount 100, maxConnections 8192, maxThreads 200
- 8단계: Tomcat 11 [AbstractProtocol.java](https://github.com/apache/tomcat/blob/11.0.x/java/org/apache/coyote/AbstractProtocol.java) — `SocketState.OPEN` → `registerReadInterest()`