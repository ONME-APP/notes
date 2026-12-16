## Check-then-act와 조건부 UPDATE

### 개념

Check-then-act는 어떤 조건을 확인한 뒤 그 결과에 따라 행동하는 코드다. 확인과 행동 사이에 다른 스레드가 같은 데이터를 바꾸면, 확인한 결과가 행동하는 시점에는 이미 틀린 값이 된다. Java 튜토리얼은 이처럼 서로 다른 스레드의 여러 단계가 같은 데이터를 두고 겹쳐 실행되는 것을 interleave라고 부른다.

![](images/img_26.png)

해결 방법은 확인과 행동을 하나로 묶어 그 사이에 끼어들 틈을 없애는 것이다. 메모리에서는 `AtomicInteger.compareAndSet(expected, new)`가 그 역할을 한다. 현재 값이 expected와 같을 때만 new로 바꾸고, 다르면 false를 돌려준다. DB에서는 조건을 WHERE에 넣은 UPDATE 한 문장이 같은 역할을 한다. InnoDB는 UPDATE가 찾은 행에 배타 잠금을 걸고, UPDATE는 실제로 바뀐 행의 수를 돌려준다. 동시에 같은 행을 바꾸려 해도 한쪽만 1을 받고, 나머지는 이미 조건이 바뀐 행을 보고 0을 받는다.

### ON:ME 사례

**대기열 확인과 등록 사이.** 워커 4개가 모두 일하고 대기열에 한 자리만 남은 상태에서 두 요청이 거의 동시에 들어오면, 둘 다 `isTryOnQueueFull()` 확인을 통과한다. 둘 다 S3 업로드를 마치고 크레딧을 차감한 뒤 작업을 등록하는데, 먼저 등록한 A가 마지막 자리를 차지해 B의 등록은 거절된다. 확인만으로는 이 상황을 막을 수 없어서, 등록이 거절되면 B를 실패로 바꾸고 크레딧을 돌려준 뒤 503으로 응답한다.

![](images/img_27.png)

**실패 처리와 환불.** 다음 문제에서 서버가 재시작된 뒤 멈춘 피팅을 찾아 실패 처리하는 복구 작업을 추가하면, 워커가 실패 처리하는 순간과 복구 작업이 같은 피팅을 실패 처리하는 순간이 겹칠 수 있다. 상태를 먼저 읽고 나서 바꾸면 둘 다 처리 중 상태를 보고 각자 환불해 한 번의 실패에 크레딧이 두 번 돌아간다. 조건부 UPDATE는 상태를 바꾸면서 확인하기 때문에 한쪽만 바뀐 행 1개를 받고, 그쪽만 환불한다.

![](images/img_28.png)

### 실험

스레드 100개가 동시에 정원 10인 자리를 차지하려고 했다. 확인과 행동 사이에 1ms를 쉬어 다른 작업(S3 업로드 같은)이 끼어드는 상황을 만들었다.

- 확인 후 차지: 세 번 실행해 31, 38, 22명이 자리를 차지했다. 정원 10을 넘었다.
- compareAndSet으로 차지: 세 번 모두 정확히 10명이었다.
- 스레드 100개가 같은 상태를 PENDING에서 FAILED로 바꾸려 했을 때, 바꾼 스레드는 1개였고 환불도 1번만 일어났다.

실험 코드: [CheckThenActDemo.java](../05-실험실/CheckThenActDemo.java)

### 참조

- Java Tutorials, Thread Interference: https://docs.oracle.com/javase/tutorial/essential/concurrency/interfere.html
- AtomicInteger: https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/concurrent/atomic/AtomicInteger.html
- MySQL, Locks Set by Different SQL Statements in InnoDB: https://dev.mysql.com/doc/refman/8.4/en/innodb-locks-set.html
- MySQL, UPDATE Statement: https://dev.mysql.com/doc/refman/8.4/en/update.html
