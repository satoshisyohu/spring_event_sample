# spring_event_sample

SpringEvent を使った非同期通知のサンプルです。

申し込みを登録するとイベントを発行し、トランザクションのコミット後に、リクエストとは別のスレッドで通知します。顧客情報の取得と通知の送信は仮実装です。

通知は、ログに出力する (既定) か、Go の通知サービスに gRPC で送るかを選べます。Cloud Run には、GitHub Actions でデプロイします。手順は [docs/deploy.md](docs/deploy.md) を参照してください。

## 設計の考え方

- **イベントは起きた事実を表す。** イベントは通知を知りません。更新後の申し込み (`ApplicationForm`) を持つだけで、通知 ID は持ちません。
- **通知するかどうかと内容は、通知側で決める。** `NotificationPolicy` がイベントを通知に変換します。通知しないこともできます。
- **通知の本文は、別アプリケーションの責務。** このアプリケーションは、通知 ID と可変文言を渡します。
- **可変文言は、原則として更新後の申し込みから取得する。**
- **登録と Publish を分ける。** 適格判定と登録は `ApplicationFormDomainService` が行い、登録した申し込みを返します。トランザクションの開始、イベントの Publish、レスポンスへの変換は `ApplicationFormServiceImpl` が行います。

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

同じイベントを `ApplicationFormAnalysisListener` も受け取り、外部の分析サービスに REST で分析を依頼します。通知とは別の非同期処理なので、片方が失敗しても、もう片方には影響しません。詳細は「分析サービスに REST で連携する」を参照してください。

gRPC で送る場合、通知サービスは通知をメモリのキューに追加してすぐに応答し、その後で非同期に送信します。

```mermaid
sequenceDiagram
    participant N as NotificationSender (Java)
    participant G as 通知サービス (Go)
    participant Q as メモリのキュー
    participant W as ワーカー

    N->>G: BatchSendNotifications (gRPC)
    G->>Q: すべての通知をキューに追加
    G-->>N: 受け付けた
    W->>Q: 取り出す
    W->>W: 送信 (仮実装はログ出力)
```

1 つのイベントから作った通知は、`BatchSendNotifications` でまとめて送ります。通知サービスは、すべての通知を受け付けるか、1 件も受け付けないかのどちらかです。1 回で送れるのは 100 件までです。100 件を超える場合、Java 側は 100 件ごとに分けて送ります。

gRPC の成功は、受け付けたことを表します。送信できたことは保証しません。

## 動かし方

必要なもの: JDK 17。通知サービスも動かす場合は Go 1.27 も必要です。

### 起動

```bash
./gradlew bootRun
```

環境ごとの設定は、プロファイルで切り替えます。

| プロファイル | ファイル | 用途 |
|---|---|---|
| 指定なし | `application.yml` | 手元での起動。すべての環境に共通する設定も書く |
| `prod` | `application-prod.yml` | Cloud Run。`application.yml` と異なる値だけを書く |

プロファイルは `SPRING_PROFILES_ACTIVE` で指定します。環境を増やす場合は、`application-<プロファイル名>.yml` を追加します。`prod` は Google Cloud の認証情報と通知サービスの URL が必要なため、手元ではそのまま起動できません。

### 申し込み

リクエストの本文はありません。

```bash
curl -X POST http://localhost:8080/applications
```

```json
{"applicationId":1,"status":"APPLIED"}
```

エラーの場合は、`ApiExceptionHandler` が例外を次の形式に変換します。想定外の例外は 500 で返し、原因はログだけに残します。

```json
{"errorCode":"SYSTEM_ERROR","errorMessage":"システムエラーが発生しました"}
```

呼び出し元は、文言ではなく `errorCode` で処理を分けます。Spring MVC の例外は、`NOT_FOUND` や `METHOD_NOT_ALLOWED` など、HTTP ステータスの名前を返します。

起動したアプリケーションのログに、通知の内容が出力されます。

```text
通知送信 notificationId=APPLICATION_ACCEPTED, targetId=1, variables={appliedAt=...}, occurredAt=...
```

顧客の状態が `ACTIVE` なら適格、それ以外は NG です。NG の場合も申し込みは登録されます。

| 適格判定 | ステータス | HTTP | 通知 ID |
|---|---|---|---|
| OK | `APPLIED` | 200 | `APPLICATION_ACCEPTED` |
| NG | `REJECTED` | 200 | `APPLICATION_REJECTED` |

顧客情報は常に `ACTIVE` を返す仮実装です。手元で NG を試す場合は、`CustomerQueryImpl` が返す値を `SUSPENDED` などに変更してください。

### 申込みの取得

申込みの登録で返った `applicationId` を指定します。

```bash
curl http://localhost:8080/applications/1
```

```json
{"applicationId":1,"status":"APPLIED","appliedAt":"2026-12-27T10:15:30.123456"}
```

該当する申込みがない場合は 404 で、`errorCode` は `APPLICATION_FORM_NOT_FOUND` です。

### 通知サービスに gRPC で送る

1 つ目のターミナルで、通知サービスを起動します。ポートは 8081 です。

```bash
cd notification-service
make run
```

2 つ目のターミナルで、アプリケーションを起動します。手元では TLS を使わないため、`SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_SSL_ENABLED=false` が必要です。

```bash
NOTIFICATION_SENDER=grpc SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_SSL_ENABLED=false ./gradlew bootRun
```

申し込むと、通知サービスのログに「通知を受け付けました」と「通知送信」が出力されます。

| 環境変数 | 既定値 | 内容 |
|---|---|---|
| `NOTIFICATION_SENDER` | `logging` | `logging` または `grpc` |
| `SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_TARGET` | `localhost:8081` | 接続先 (`host:port`) |
| `SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_SSL_ENABLED` | `true` | TLS を使わない場合は `false` |
| `NOTIFICATION_GRPC_AUTH` | `none` | `none` または `google-id-token` (Cloud Run のサービス間認証) |
| `NOTIFICATION_GRPC_AUDIENCE` | なし | `google-id-token` の場合は必須。接続先の URL |
| `NOTIFICATION_GRPC_DEADLINE` | `5s` | 1 回の呼び出しの期限。停止時の待ち時間 (6 秒) より短くする |

gRPC のクライアントは、Spring gRPC の `@ImportGrpcClients` で作ります (`GrpcNotificationConfig`)。接続先と TLS は、Spring Boot のチャネルの設定 (`spring.grpc.client.channel.notification`) で指定します。チャネルのその他の設定 (keep-alive など) も、同じ場所で指定できます。

通知サービスへの呼び出しは、`GrpcCallLoggingInterceptor` がメソッド、ステータス、所要時間をログに出力します。インターセプターの適用範囲は、次のように使い分けます。

| 適用範囲 | 方法 |
|---|---|
| 特定のチャネルだけ | `GrpcChannelBuilderCustomizer` の Bean で、チャネル名を判定して `builder.intercept(...)` を呼ぶ (`GrpcNotificationConfig` が例) |
| すべてのチャネル | `ClientInterceptor` の Bean に `@GlobalClientInterceptor` を付ける |

接続仕様は [proto/notification/v1/notification.proto](proto/notification/v1/notification.proto) です。Java のコードはビルド時に生成します。Go の生成コードはリポジトリに含めているため、`.proto` を変更した場合は `notification-service` で `make generate` を実行してください (`protoc` が必要です)。

### 分析サービスに REST で連携する

申し込みを登録すると、コミット後に次のリクエストを送ります。適格判定が NG の申し込みも対象です。

```text
POST {ANALYSIS_BASE_URL}/application-analyses
{"applicationId":1,"status":"APPLIED","appliedAt":"2026-01-02T00:00:00Z"}
```

2xx の応答を成功とみなします。503、504、接続の失敗、タイムアウトの場合は、最大 2 回 (初回を含めて 3 回まで) 再送します。再送の間隔は、約 0.5 秒、約 1 秒と広げます。複数のインスタンスが同時に再送しないように、間隔にはばらつきを加えます。初回の開始から 30 秒を超える場合は、再送しません。その他の失敗は再送しません。504 とタイムアウトは、分析サービスが受け付け済みのことがあります。分析サービスは、同じ `applicationId` の依頼が複数回届いても、1 件として扱う必要があります。

分析の結果は受け取りません。API の定義は、`@HttpExchange` を付けたインターフェース (`AnalysisApi`) にあります。実装は、`@ImportHttpServices` (`AnalysisClientConfig`) で Spring が作ります。接続先とタイムアウトは、`application.yml` の `spring.http.serviceclient.analysis` で指定します。

分析サービスへの呼び出しは、`RestCallLoggingInterceptor` がメソッド、パス、ステータス、所要時間をログに出力します。再送した場合は、送った回数だけ出力します。インターセプターの適用範囲は、次のように使い分けます。

| 適用範囲 | 方法 |
|---|---|
| 特定のグループだけ | `RestClientHttpServiceGroupConfigurer` の Bean で、グループを `filterByName` で絞って `builder.requestInterceptor(...)` を呼ぶ (`AnalysisClientConfig` が例) |
| Spring Boot が設定するすべての `RestClient` | `RestClientCustomizer` の Bean で `builder.requestInterceptor(...)` を呼ぶ |

実際の分析サービスはまだないため、既定では本アプリケーションのスタブ (`AnalysisStubController`) に送ります。スタブは、受け付けたことをログに出力して 202 を返すだけです。実際の分析サービスに接続する場合は、`ANALYSIS_BASE_URL` を変更し、`stub` パッケージを削除してください。

| 環境変数 | 既定値 | 内容 |
|---|---|---|
| `ANALYSIS_BASE_URL` | `http://localhost:<待ち受けポート>/stub` | 接続先の URL |
| `ANALYSIS_CONNECT_TIMEOUT` | `1s` | 接続のタイムアウト |
| `ANALYSIS_READ_TIMEOUT` | `3s` | 応答のタイムアウト |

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

単体テスト (Groovy、Spock) と結合テスト (JUnit) を実行します。

```bash
./gradlew test integrationTest
```

通知サービスのテストは、次のコマンドで実行します。

```bash
cd notification-service
go test ./...
```

非同期の通知について、次の点を確認しています。

- 適格判定の結果に応じた通知を送る
- コミット後に別スレッドで通知し、呼び出し元を待たせない
- ロールバックした場合は通知しない
- 通知に失敗しても、申し込みの登録は成功する
- 一部の通知ルールが失敗しても、残りは通知する
- 1 つのイベントから作った通知は、1 回の送信でまとめて送る

分析の依頼についても、コミット後に別スレッドで送ること、ロールバックした場合は送らないこと、失敗しても登録と通知は成功することを確認しています。

`ApplicationFormApiIT` は、申し込みのリクエストから外部サービスへの送信までを通して確認する結合テストです。アプリケーションを実際のポートで起動し、通知サービスと分析サービスをテスト用のサーバーに置き換えます。結合テストだけを実行する場合は、次のコマンドを使います。

```bash
./gradlew integrationTest
```

テストログに出る「通知に失敗しました」というエラーは、失敗時のテストで意図的に発生させたものです。「分析の依頼に失敗しました」というエラーは、テストの既定の接続先を、接続できないポートにしているためにも出ます (`src/test/resources/config/application.yml`)。

## ログの紐づけ

1 回のリクエストで出力するログは、同じトレース ID になります。次の区間で引き継ぎます。

| 区間 | 引き継ぐ方法 |
|---|---|
| リクエストのスレッドから、非同期のスレッド | `ContextPropagatingTaskDecorator` (`AsyncConfig`) |
| Java から Go | gRPC のメタデータの `traceparent` |
| Java から分析サービス | HTTP ヘッダーの `traceparent` |
| Go の受け付けから、キューのワーカー | 通知と一緒にトレース情報を保持して、ワーカーで復元する |

コントローラーの処理の開始と終了は、AOP (`ControllerLoggingAspect`) で出力します。引数と戻り値は出力しません。非同期の通知は、終了のログより後に出力されることがあります。

手元の Java のログは、`[トレースID-スパンID]` の形式で表示します。Go のログは `traceId` の項目です。Cloud Run での確認方法は [docs/deploy.md](docs/deploy.md) を参照してください。

## パッケージ構成

`src/main/java/com/example/springeventsample` の主な構成です。

| パッケージ | 役割 |
|---|---|
| `controller` / `dto` | API の入口、例外の変換 (`ApiExceptionHandler`)、レスポンスの形式 |
| `service` | トランザクションの開始、イベントの Publish、通知と分析依頼のリスナー、顧客情報の取得と分析依頼のインターフェース |
| `domain.applicationform` | 申し込み、申し込みの登録、申し込みのイベント、保存先のインターフェース (`ApplicationFormRepository`) |
| `domain.customer` | 顧客 |
| `domain.notification` | 通知ルール、通知内容、送信のインターフェース (`NotificationSender`) |
| `domain.eligibility` | 適格判定 (`EligibilityDomainService`) と、判定のルール、基準値 |
| `config` | 非同期処理の有効化 (`AsyncConfig`)、現在時刻の取得元 (`ClockConfig`) |
| `logging` | コントローラーの開始と終了のログ、Cloud Logging 向けの JSON 形式 |
| `adapter` | インターフェースの実装。DB、顧客情報の取得 (仮実装)、通知の送信 (ログ出力または gRPC)、分析の依頼 (REST) |
| `stub` | 外部の分析サービスの代わりになるエンドポイント |

`domain` は、`service`、`adapter`、`dto` などの外側のパッケージに依存しません。DB や通知の送信が必要な場合は、`domain` にインターフェースを置き、`adapter` で実装します。

`adapter.grpc` は名前だけで、gRPC の通信はしていません。通知を gRPC で送るコードは `adapter.notification` にあります。

そのほかのディレクトリは次のとおりです。

| ディレクトリ | 内容 |
|---|---|
| `proto` | Java と Go で共有する接続仕様 |
| `notification-service` | Go の通知サービス |
| `deploy` / `.github/workflows` | GCP の初期設定と、テスト・デプロイの自動化 |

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
        if (applicationForm.status() != ApplicationStatus.REJECTED) {
            return Optional.empty(); // 通知しない
        }
        return Optional.of(new Notification(
                NotificationId.APPLICATION_REJECTED, // 追加する通知の ID に置き換える
                String.valueOf(applicationForm.id()),
                Map.of(), // 可変文言
                applicationForm.updatedAt()));
    }
}
```

1 つの通知ルールが送る通知は、最大 1 件です。1 つのイベントで複数の通知を送る場合は、通知ルールを複数作ります。同じイベントから作った通知は、リスナーが 1 回の送信にまとめます。

### 新しいイベントを追加する

1. `DomainEvent` を実装したイベントを作ります。
2. サービスのトランザクション内で、`ApplicationEventPublisher` を使って発行します。
3. 通知が必要なら、通知ルールを追加します。

## 注意点と制限

- **トランザクション外で発行したイベントは通知されません。** 例外も発生しません。
- **通知は失われる可能性があります。** 再送の仕組みはありません。送信に失敗した場合はログを残すだけです。通知前にアプリケーションが停止した場合も、失われる可能性があります。確実に届ける必要がある場合は、Transactional Outbox などを検討してください。
- **イベントに Entity を渡さないでください。** イベントは別スレッドで処理します。Entity を渡すと、Publish 後の変更が通知内容に影響したり、遅延読み込みの関連を通知側で読み込めなかったりする可能性があります。`ApplicationForm` のような不変のオブジェクトに、必要な値を移して渡します。
- **分析の依頼も失われる可能性があります。** 再送は最大 2 回です。再送もすべて失敗した場合は、ログを残すだけです。再送の途中で停止した場合は、停止時の待ち時間 (6 秒) を超えて失われることがあります。
- **スレッドプールは、停止時の待機以外は Spring Boot の標準設定です。** 停止時は非同期の通知の完了を最大 6 秒待ちます。キューに上限はないため、本番で使う場合は検討してください。
- **通知サービスのキューはメモリ上にあります。** 上限は 100 件で、インスタンスごとに独立しています。送信に失敗した場合は再送しません。停止時は残りを送り、送りきれなかった通知はログに残します。異常終了や強制終了の場合は、ログに残らないまま失われます。
- **通知サービスが受け付けられない場合も、再送しません。** キューが満杯 (`RESOURCE_EXHAUSTED`)、停止中 (`UNAVAILABLE`)、期限切れなどの場合、Java 側はログを残すだけです。
- **同じイベントの通知は、まとめて成功するか、まとめて失敗します。** 1 件でも不正な通知があると、同じ呼び出しの通知はすべて受け付けられません。100 件を超えて分けて送った場合は、成功した呼び出しの分だけが受け付けられます。
- **トレース ID はログの紐づけだけに使います。** スパンは送信しないため、処理の区間ごとの時間を画面で見ることはできません。
- **クラウドの実行環境では、レスポンス後の処理に注意してください。** たとえば Cloud Run のリクエストベース課金では、レスポンスを返した後の CPU が制限されるため、非同期の通知が遅れたり失われたりする可能性があります。このリポジトリのデプロイ設定では、両方のサービスに常時 CPU を割り当てます。料金への影響は [docs/deploy.md](docs/deploy.md) を参照してください。
- 認証はないため、登録者と更新者は `system` で固定しています。
