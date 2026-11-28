# spring_event_sample

SpringEvent を使った非同期通知のサンプルです。

申し込みを登録するとイベントを発行し、トランザクションのコミット後に、リクエストとは別のスレッドで通知します。顧客情報の取得と通知の送信は仮実装です。

## 設計の考え方

- **イベントは起きた事実を表す。** イベントは通知を知りません。更新後の Entity を持つだけで、通知 ID は持ちません。
- **通知するかどうかと内容は、通知側で決める。** `NotificationPolicy` がイベントを通知に変換します。通知しないこともできます。
- **通知の本文は、別アプリケーションの責務。** このアプリケーションは、通知 ID と可変文言を渡します。
- **可変文言は、原則として更新後の Entity から取得する。**

## 処理の流れ

```mermaid
sequenceDiagram
    participant C as クライアント
    participant S as ApplicationFormService
    participant DB as H2
    participant L as NotificationEventListener
    participant P as NotificationPolicy
    participant N as NotificationSender

    C->>S: POST /applications
    S->>DB: 申し込みを登録
    S->>S: ApplicationFormUpdatedEvent を発行
    S->>DB: コミット
    par リクエストのスレッド
        S-->>C: 200 (applicationId, status)
    and 非同期のスレッド
        S-)L: コミット後にイベントを受け取る
        L->>P: イベントを渡す
        P-->>L: 通知内容 (通知しない場合は空)
        L->>N: 通知を送る
    end
```

レスポンスと通知は別のスレッドで処理するため、どちらが先に完了するかは決まっていません。

## 動かし方

必要なもの: JDK 17

### 起動

```bash
./gradlew bootRun
```

### 申し込み

リクエストの本文はありません。

```bash
curl -X POST http://localhost:8080/applications
```

```json
{"applicationId":1,"status":"APPLIED"}
```

起動したアプリケーションのログに、通知の内容が出力されます。

```text
通知送信 notificationId=APPLICATION_ACCEPTED, targetId=1, variables={appliedAt=...}, occurredAt=...
```

顧客の状態が `ACTIVE` なら適格、それ以外は NG です。NG の場合も申し込みは登録されます。

| 適格判定 | ステータス | HTTP | 通知 ID |
|---|---|---|---|
| OK | `APPLIED` | 200 | `APPLICATION_ACCEPTED` |
| NG | `REJECTED` | 200 | `APPLICATION_REJECTED` |

顧客情報は常に `ACTIVE` を返す仮実装です。手元で NG を試す場合は、`CustomerQuery` が返す値を `SUSPENDED` などに変更してください。

### データの確認

DB は H2 のインメモリ DB です。アプリケーションを停止すると、データは消えます。

起動中に http://localhost:8080/h2-console を開き、次の値で接続します。

| 項目 | 値 |
|---|---|
| JDBC URL | `jdbc:h2:mem:testdb` |
| User Name | `sa` |
| Password | 空欄 |

```sql
SELECT * FROM application_form;
```

### テスト

```bash
./gradlew test
```

非同期の通知について、次の点を確認しています。

- 適格判定の結果に応じた通知を送る
- コミット後に別スレッドで通知し、呼び出し元を待たせない
- ロールバックした場合は通知しない
- 通知に失敗しても、申し込みの登録は成功する
- 一部の通知に失敗しても、残りは通知する

テストログに出る「通知に失敗しました」というエラーは、失敗時のテストで意図的に発生させたものです。

## パッケージ構成

`src/main/java/com/example/loan` の主な構成です。

| パッケージ | 役割 |
|---|---|
| `controller` / `service` | 申し込みの受け付けと登録、イベントの発行 |
| `domain.rule` / `config` | 適格判定。非同期処理の有効化 (`AsyncConfig`) も `config` にあります |
| `event` | 起きた事実を表すイベント |
| `notification` | 共通リスナー、通知ルール、通知内容、送信のインターフェース |
| `adapter` | DB、顧客情報の取得 (仮実装)、通知の送信 (ログ出力) |

`adapter.grpc` は名前だけで、gRPC の通信はしていません。

## 通知の追加

### 既存のイベントに通知を追加する

`NotificationPolicy` を実装して、Bean として登録します。必要に応じて `NotificationId` に値を追加します。サービスとリスナーの変更は不要です。

```java
@Component
public class SampleNotificationPolicy implements NotificationPolicy<ApplicationFormUpdatedEvent> {

    @Override
    public Class<ApplicationFormUpdatedEvent> eventClass() {
        return ApplicationFormUpdatedEvent.class;
    }

    @Override
    public Optional<Notification> toNotification(ApplicationFormUpdatedEvent event) {
        var applicationForm = event.applicationForm();
        if (applicationForm.getStatus() != ApplicationStatus.REJECTED) {
            return Optional.empty(); // 通知しない
        }
        return Optional.of(new Notification(
                NotificationId.APPLICATION_REJECTED, // 追加する通知の ID に置き換える
                String.valueOf(applicationForm.getId()),
                Map.of(), // 可変文言
                applicationForm.getUpdatedAt()));
    }
}
```

1 つの通知ルールが送る通知は、最大 1 件です。1 つのイベントで複数の通知を送る場合は、通知ルールを複数作ります。

### 新しいイベントを追加する

1. `DomainEvent` を実装したイベントを作ります。
2. サービスのトランザクション内で、`ApplicationEventPublisher` を使って発行します。
3. 通知が必要なら、通知ルールを追加します。

## 注意点と制限

- **トランザクション外で発行したイベントは通知されません。** 例外も発生しません。
- **通知は失われる可能性があります。** 再送の仕組みはありません。送信に失敗した場合はログを残すだけです。通知前にアプリケーションが停止した場合も、失われる可能性があります。確実に届ける必要がある場合は、Transactional Outbox などを検討してください。
- **イベントの Entity は参照だけにしてください。** 値のコピーではなく、同じオブジェクトを別スレッドに渡します。発行後に変更すると、通知内容に影響する可能性があります。遅延読み込みの関連を追加した場合は、通知側で読み込みに失敗することがあります。
- **スレッドプールは Spring Boot の標準設定です。** 本番で使う場合は、キューの上限や停止時の待機などを検討してください。
- **分散トレーシングには対応していません。** リクエストと通知のスレッドを、トレース ID で紐づける設定はありません。
- **クラウドの実行環境では、レスポンス後の処理に注意してください。** たとえば Cloud Run のリクエストベース課金では、レスポンスを返した後の CPU が制限されるため、非同期の通知が遅れたり失われたりする可能性があります。
- 認証はないため、登録者と更新者は `system` で固定しています。
