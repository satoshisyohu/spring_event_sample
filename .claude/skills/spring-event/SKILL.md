---
name: spring-event
description: >-
  本リポジトリで Spring のイベントと通知を実装・変更するときの手順と注意点。
  イベント、リスナー、通知(NotificationPolicy)、コミット後の非同期処理の実装及びテストで使う。
  「イベント」と明示されなくても使うこと。
---

# 本リポジトリでの Spring Event の実装

本リポジトリは、申込みの登録が**コミットされた後**に、**別スレッドで**通知を送る。
下記の方針は、既存のコードと、コードの動作を確認しているテストに基づく。方針から外れると、通知が漏れる、二重に送る、トレース ID が切れる、のいずれかが起きる。

## 全体像

```
ApplicationFormServiceImpl.apply()  (@Transactional)
  ├─ applicationFormDomainService.apply(...)  適格判定と登録。登録した ApplicationForm を返す
  └─ eventPublisher.publishEvent(new ApplicationFormUpdatedEvent(applied))
        │  コミットされたときだけ、別スレッド(task-N)で
        ▼
NotificationEventListener.handle(DomainEvent)
  └─ 全 NotificationPolicy を評価 → Notification のリスト → NotificationSender.send() で1回にまとめて送る
```

| 役割 | 場所 |
|---|---|
| イベント | `domain/applicationform/` など、対象の概念のパッケージ(`domain/DomainEvent` を実装した record) |
| Publish | サービスの `@Transactional` なメソッド(例: `service/impl/ApplicationFormServiceImpl`) |
| 受け取り | `service/NotificationEventListener`(`DomainEvent` 全体を1つで受ける) |
| 通知の定義 | `domain/notification/*NotificationPolicy`(Bean) |
| 送信 | `domain/notification/NotificationSender`(実装は `adapter/notification/` に logging と gRPC がある。gRPC は `@ImportGrpcClients` のスタブで `BatchSendNotifications` を呼ぶ) |
| 非同期の設定 | `config/AsyncConfig`、`application.yml` の `spring.task.execution.shutdown` |

## 作業を選ぶ

### A. 既存のイベントに通知を足す、新しい種類の通知を足す
**リスナーもサービスも変更しない。** `NotificationPolicy<E>` を実装して `@Component` にするだけで、リスナーが `List<NotificationPolicy<?>>` で拾う。
- `toNotification` が `Optional.empty()` を返せば通知しない。
- 通知の ID を増やす場合は `NotificationId` に値を足す。**`name()` がそのまま gRPC の `notification_id` として Go のサービスに渡る**。本文は通知側が ID から決めるので、名前は慎重に付ける。変更は通知側と合わせる(`notification-service/`)。ｆ
- コード例は README の「通知の追加」の節にある。重複して書かないので、そちらを見る。

### B. 新しいイベントを足す
1. `domain/` の対象の概念のパッケージ(例: `domain/applicationform/`)に record を作り、`DomainEvent` を実装する。
2. Publish は、`@Transactional` なメソッドの中で、登録の後に `eventPublisher.publishEvent(...)` を呼ぶ。この時点はコミット前で、リスナーはコミット後に動く。
3. 通知する場合は A の `NotificationPolicy` を足す。通知以外の処理が必要なら、下記の「C. リスナーを足す(通知以外の処理)」。

イベントの中身の方針:
- **値か、不変のドメインのオブジェクトを渡す**(例: `ApplicationForm`)。リスナーは別スレッドで動くので、JPA のエンティティは渡さない。必要な値は、DomainService がドメインのオブジェクトに移して返す。
- **Publish は、DomainService ではなく呼び出し側のサービスで行う。** `@Transactional` もサービスに付ける。DomainService だけに付けると、Publish がトランザクションの外になり、リスナーが呼ばれない。
- 個人情報やトークンは入れない。ログに出る可能性がある。

### C. リスナーを足す(通知以外の処理)
次の3点をそろえる。`service/ApplicationFormAnalysisListener`(外部サービスに REST で依頼する)が見本。
外部サービスの呼び出しは、`service` にインターフェース、`adapter` に実装を置く。タイムアウトの合計は、停止時の待ち時間(6秒)より短くする。
```java
@Async
@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
public void handle(XxxEvent event) { ... }
```
- **`AFTER_COMMIT`:** ロールバックされた変更を通知しないため。
- **`@Async`:** 通知の遅さや失敗を、リクエストに影響させないため。
- **例外を握る:** `@Async` のリスナーの例外は、呼び出し元に届かない。1件の失敗で他の処理を止めないよう、`NotificationEventListener` のように個別に `try/catch` してログに残す。ログにはクラス名などを出し、イベントの中身は出さない。
- **コミット後に DB を書く場合:** 元のトランザクションは終わっているので、`@Transactional(propagation = REQUIRES_NEW)` が必要。付けないと、書き込みが無視される。

## 落とし穴

- **トランザクションの外で Publish すると、リスナーは呼ばれない。** `@TransactionalEventListener` は、トランザクションがないと、エラーも出さずに実行されない(`fallbackExecution` が false)。Publish するメソッドに `@Transactional` があるか確認する。
- **`@Async` のスレッドプールを自前で作らない。** `AsyncConfig` の `TaskDecorator`(`ContextPropagatingTaskDecorator`)が、トレース ID を別スレッドに引き継いでいる。独自の `Executor` を足すと、ログのトレース ID が切れる。やむを得ない場合は、同じ `TaskDecorator` を設定する。
- **停止時の待ち時間を変えない。** `application.yml` で、非同期の処理の完了を最大6秒待つ(Cloud Run の停止猶予は10秒)。処理を長くする場合は、この関係を見直す。
- **通知の再送はしない。** 失敗した通知は、ログに残るだけ。分析の依頼だけは、一時的な失敗の場合に最大2回再送する(`AnalysisApi` の `@Retryable`)。再送や永続化が必要なら、設計の相談から始める。

## テスト

実際のコードは `src/test/.../service/` にある。型に合わせて書く。

- **リスナーと Policy のロジック:** Spring を起動せず、コンストラクタで組み立てる(`NotificationEventListenerTest`)。複数の定義を1回の送信にまとめる、空を返す、対象外のイベント、一部が失敗しても残りは通知、送信の失敗を握る、を確認する。
- **コミット後・非同期の振る舞い:** `@SpringBootTest` と `@MockitoSpyBean NotificationSender`(`ApplicationFormNotificationTest`)。
  - 送信される側は、非同期なので `verify(..., timeout(3000))` で待つ。`Thread.sleep` は使わない。
  - **送られないこと**は `verify(..., after(500).never())` で確認する(ロールバックのテスト)。
  - 別スレッドで動くことは、送信側のスレッド名が `task-` で始まることと、呼び出し元がブロックされないことで確認する。
  - 通知に失敗しても、登録は成功することも確認する。
- DB の日時はマイクロ秒に丸められるので、日時の比較には誤差を許す。

実行は、リポジトリのルートで `./gradlew check`。完了を報告する前に、必ず通す。

## 終わる前に確認する

- [ ] Publish する側が `@Transactional` である
- [ ] リスナーが `@Async` + `AFTER_COMMIT` で、例外を握っている
- [ ] 独自の Executor を作っていない
- [ ] 正常、ロールバック、通知の失敗、の3つをテストした
- [ ] `NotificationId` を足した場合、通知側(`notification-service/`)と README も更新した
