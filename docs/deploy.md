# Cloud Run へのデプロイ

このリポジトリを、GitHub Actions から Google Cloud Run にデプロイする手順です。

## 構成

```mermaid
flowchart LR
    U["利用者 (IAM の認証が必要)"] -->|HTTPS| A["Cloud Run: application-api<br>Java / HTTP"]
    A -->|"gRPC (TLS) と ID トークン"| N["Cloud Run: notification-service<br>Go / gRPC (h2c)"]
    A --- H[("H2 インメモリ DB")]
    N --- Q[("メモリ上の通知キュー<br>インスタンスごと")]

    G["GitHub Actions"] -->|"Workload Identity Federation"| D["デプロイ用 SA"]
    D -->|push| R["Artifact Registry: spring-event-sample"]
    D -->|deploy| A
    D -->|deploy| N
```

| ファイル | 内容 |
|---|---|
| `Dockerfile` / `.dockerignore` | application-api のイメージ。ビルドコンテキストはリポジトリのルート (`proto/` を含む) |
| `notification-service/Dockerfile` | notification-service のイメージ。ビルドコンテキストは `notification-service/` (BuildKit が必要) |
| `.github/workflows/ci-deploy.yml` | テストとデプロイ |
| `deploy/setup-gcp.sh` | Google Cloud の初期設定 |

notification-service は、通知を受け付けるとメモリのキューに積んですぐに応答し、非同期で送信します。**成功の応答は「受け付けた」ことを意味し、送信の完了は保証しません。**

### ワークフローの動き

| きっかけ | テスト (Java / Go 1.27 系) | デプロイ |
|---|---|---|
| Pull Request | 実行 | しない |
| `main` への push | 実行 | テストが成功したら実行 |
| 手動実行 (`workflow_dispatch`) | 実行 | `main` を選んだ場合のみ実行 |

デプロイは、2 つのイメージをコミット SHA のタグで Artifact Registry に push した後、notification-service、application-api の順に行います。application-api には、デプロイした notification-service の URL を渡します。

必要なリポジトリ変数がそろうまで、デプロイは**失敗ではなくスキップ**になります (実行結果に通知が表示されます)。Google Cloud の準備前にマージしてもかまいません。

### Cloud Run の設定

| 項目 | application-api | notification-service | 理由 |
|---|---|---|---|
| 呼び出し | 非公開 (IAM) | 非公開 (IAM) | application-api に認証がなく、POST のたびに DB に書き込むため |
| Ingress | `all` | `all` | VPC を使わず、`run.app` の URL で呼び出すため。アクセスは IAM で制限する |
| 課金方式 (CPU の割り当て) | インスタンスベース (常時) | インスタンスベース (常時) | どちらも、応答を返した後に非同期で処理するため (`--no-cpu-throttling`) |
| CPU / メモリ | 1 / 512MiB | 1 / 512MiB | 常時割り当てで指定できる最小値 (CPU が 1 未満の場合はリクエストベースの課金が必須。インスタンスベースの課金は 512MiB 以上が必要) |
| 起動時の CPU ブースト | 無効 | 無効 | ブーストした CPU にも課金されるため (`--no-cpu-boost`) |
| 最小インスタンス | 0 (変更できる) | 0 | 下の「コストと制限」を参照 |
| 最大インスタンス | 1 | 1 | 費用の増加を抑える。application-api の H2 は、インスタンス間でデータを共有できない |
| HTTP/2 | 使わない | `--use-http2` | gRPC には HTTP/2 が必要 |

application-api の環境変数は、ワークフローがデプロイのたびに**まとめて置き換えます**。コンソールなどで手動追加した環境変数は、次のデプロイで消えます。追加する場合は、ワークフローに書いてください。

環境変数で渡すのは、プロファイルの指定と、デプロイ時に決まる値だけです。デプロイのたびに変わらない値は、`prod` プロファイル (`src/main/resources/application-prod.yml`) に書きます。同じ項目を両方で指定した場合は、環境変数が優先されます。

| 環境変数 | 値 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_TARGET` | `<notification-service のホスト>:443` |
| `NOTIFICATION_GRPC_AUDIENCE` | `https://<notification-service のホスト>` |
| `NOTIFICATION_GRPC_DEADLINE` | 任意。同じ名前のリポジトリ変数がある場合のみ設定 |
| `GOOGLE_CLOUD_PROJECT` | プロジェクト ID (ログをトレースに関連付ける) |

`prod` プロファイルで指定する内容は、次のとおりです。

- 通知を gRPC で送り、ID トークンで認証する
- H2 コンソールを無効にする
- ログを JSON で出力する

notification-service には、`GOOGLE_CLOUD_PROJECT` だけを設定します。

### 権限

| サービスアカウント | 付ける権限 |
|---|---|
| `application-api-runtime` (application-api の実行用) | notification-service に対する `roles/run.invoker` のみ |
| `notification-runtime` (notification-service の実行用) | なし |
| `github-deployer` (GitHub Actions のデプロイ用) | `roles/run.developer` (プロジェクト)、`roles/artifactregistry.writer` (リポジトリ `spring-event-sample` のみ)、`roles/iam.serviceAccountUser` (上の 2 つの実行用 SA のみ) |

- サービスアカウントの JSON キーは作りません。
- Workload Identity プロバイダーは、リポジトリとオーナーの**数値 ID** が一致するトークンだけを受け付けます。
- `github-deployer` を借用できるのは、そのリポジトリの **`main` ブランチ**で実行したワークフローだけです。
- `github-deployer` は、IAM ポリシーを変更できません。そのため、サービスの作成と呼び出し権限の設定は、`setup-gcp.sh` が手元の権限で行います。ワークフローに `--allow-unauthenticated`、`--no-allow-unauthenticated`、`--no-invoker-iam-check` を追加すると、権限が足りずに失敗するか、公開設定が反映されません。
- `roles/run.developer` はプロジェクト全体に効くため、同じプロジェクトの他の Cloud Run サービスも変更できます。**このアプリケーション専用のプロジェクト**を使ってください。
- `main` に変更を入れられる人は、デプロイ用 SA の権限で操作できます。`main` には、ブランチ保護 (ルールセット) で Pull Request とテストの成功を必須にすることをおすすめします。

## セットアップ

手順 1 から 5 は、自分で行う作業です。

### 事前に必要なもの

- Google Cloud CLI (`gcloud`)
- `curl` と `python3` (GitHub の数値 ID の取得に使います)
- 非公開リポジトリの場合は、ログイン済みの GitHub CLI (`gh`)。使わない場合は、手順 3 で `--repo-id` と `--owner-id` を指定します
- プロジェクトのオーナー相当の権限

### 1. Google Cloud プロジェクトを用意する

1. [Google Cloud コンソール](https://console.cloud.google.com/)で、専用のプロジェクトを作ります。
2. プロジェクトに、請求先アカウントを紐づけます (課金の有効化)。
3. 意図しない課金に気づけるように、予算アラートの設定をおすすめします。予算アラートは通知するだけで、利用は止まりません。

### 2. gcloud にログインする

```bash
gcloud auth login
```

### 3. 初期設定のスクリプトを実行する

リポジトリのルートで実行します。`<...>` は自分の値に置き換えてください。

```bash
deploy/setup-gcp.sh --project-id <PROJECT_ID> --repo <OWNER>/<REPO>
```

| オプション | 説明 |
|---|---|
| `--region` | 既定は `asia-northeast1` |
| `--repo-id` / `--owner-id` | GitHub の数値 ID。省略すると取得します |
| `--pool-id` / `--provider-id` | 既定は `spring-event-sample-github` / `github-oidc` |

スクリプトは、次のことを行います。

1. 必要な API を有効にする
2. Artifact Registry のリポジトリ `spring-event-sample` を作り、古いイメージを削除するクリーンアップポリシー (`deploy/artifact-cleanup-policy.json`) を設定する
3. 3 つのサービスアカウントを作り、権限を付ける
4. Workload Identity のプールとプロバイダーを作り、`main` ブランチからの借用を許可する
5. 2 つの Cloud Run サービスがなければ、仮のイメージ (`us-docker.pkg.dev/cloudrun/container/hello`) で非公開のサービスを作る
6. `application-api-runtime` に、notification-service の呼び出しを許可する

何度実行してもかまいません。既存の Cloud Run サービスのイメージや公開設定は変更しません。クリーンアップポリシーは、実行のたびにファイルの内容で設定し直します。同じ名前のプロバイダーが別の条件で存在する場合は、上書きせずに停止します。

### 4. GitHub のリポジトリ変数を登録する

GitHub のリポジトリで **Settings > Secrets and variables > Actions > Variables** を開き、次の変数を登録します。**Secrets ではなく Variables** に登録してください。値は、スクリプトの最後に表示されます (`gh` で登録するコマンドも表示されます)。

| 変数 | 値の例 |
|---|---|
| `GCP_PROJECT_ID` | `<PROJECT_ID>` |
| `GCP_REGION` | `asia-northeast1` |
| `GCP_WORKLOAD_IDENTITY_PROVIDER` | `projects/<番号>/locations/global/workloadIdentityPools/spring-event-sample-github/providers/github-oidc` |
| `GCP_DEPLOYER_SERVICE_ACCOUNT` | `github-deployer@<PROJECT_ID>.iam.gserviceaccount.com` |

次の変数は任意です。

| 変数 | 既定 | 説明 |
|---|---|---|
| `APPLICATION_API_MIN_INSTANCES` | `0` | application-api の最小インスタンス数。`0` か `1` を指定します |
| `NOTIFICATION_GRPC_DEADLINE` | アプリケーションの既定 (`5s`) | gRPC の呼び出し期限 |

値を登録するのは、**リポジトリ**の変数です。Environment の変数は使いません。

### 5. デプロイする

次のどちらかを行います。権限の反映に数分かかることがあるため、直後に認証で失敗した場合は、少し待って再実行してください。

- `main` に push する (Pull Request をマージする)
- **Actions > CI and deploy > Run workflow** で、`main` を選んで実行する (ワークフローが `main` にある場合)

リポジトリ変数を登録しただけでは、デプロイは始まりません。

## デプロイの確認

次のコマンドで使う値を、先に設定します。

```bash
PROJECT_ID=<PROJECT_ID>
REGION=asia-northeast1
```

1. GitHub の Actions で、`Deploy to Cloud Run` が**成功** (スキップではない) になっていることを確認します。実行結果の Summary に、2 つのサービスの URL が表示されます。

2. application-api を呼び出します。非公開のため、次のどちらかの方法を使います。呼び出すアカウントには、`roles/run.invoker` を含む権限が必要です (プロジェクトのオーナーは呼び出せます)。

   **方法 A: プロキシを使う。** 起動したままにして、別のターミナルから呼び出します。初回は、プロキシ用のコンポーネントのインストールを求められることがあります。

   ```bash
   gcloud run services proxy application-api --project "$PROJECT_ID" --region "$REGION" --port 8080
   ```

   ```bash
   curl -X POST http://localhost:8080/applications
   ```

   **方法 B: ID トークンを付けて直接呼び出す。**

   ```bash
   URL="$(gcloud run services describe application-api --project "$PROJECT_ID" --region "$REGION" --format 'value(status.url)')"
   curl -X POST -H "Authorization: Bearer $(gcloud auth print-identity-token)" "$URL/applications"
   ```

   次のような応答が返れば成功です。

   ```json
   {"applicationId":1,"status":"APPLIED"}
   ```

3. 通知が処理されたことを、**両方のログ**で確認します。application-api の 200 の応答は、通知の成功を意味しません。また、notification-service が application-api に返す成功の応答は「受け付けた」ことだけを意味します。送信の結果は、notification-service のログで確認します。ログの反映には、少し時間がかかることがあります。

   application-api のログ (`通知送信 ...` があれば送信に成功。失敗した場合はエラーのログが出ます):

   ```bash
   gcloud logging read 'resource.type="cloud_run_revision" AND resource.labels.service_name="application-api" AND jsonPayload.message:"通知"' \
     --project "$PROJECT_ID" --freshness 1h --limit 20 \
     --format 'value(timestamp, jsonPayload.traceId, jsonPayload.message)'
   ```

   notification-service のログ (`通知送信` と通知 ID があれば受信に成功):

   ```bash
   gcloud logging read 'resource.type="cloud_run_revision" AND resource.labels.service_name="notification-service" AND jsonPayload.message:"通知"' \
     --project "$PROJECT_ID" --freshness 1h --limit 20 \
     --format 'value(timestamp, jsonPayload.traceId, jsonPayload.message, jsonPayload.notificationId, jsonPayload.targetId)'
   ```

   例外の詳細は、同じログの `jsonPayload.stack_trace` に出力されます。上の表示には含まれないため、失敗した場合はコンソールのログ画面で確認してください。

4. トークンなしでは呼び出せないことを確認します。`403` が表示されれば、非公開です。

   ```bash
   URL="$(gcloud run services describe application-api --project "$PROJECT_ID" --region "$REGION" --format 'value(status.url)')"
   curl -s -o /dev/null -w '%{http_code}\n' -X POST "$URL/applications"
   ```

## トレース ID でログを追う

1 回のリクエストの処理は、両方のサービスのログに同じトレース ID (`traceId`) を出力します。

1. 上の手順 3 の結果などから、調べたい `traceId` を確認します。
2. 次のコマンドで、両方のサービスのログを時刻順に表示します。

```bash
TRACE_ID=<traceId>
gcloud logging read "resource.type=\"cloud_run_revision\" AND jsonPayload.traceId=\"$TRACE_ID\"" \
  --project "$PROJECT_ID" --freshness 1h --order asc \
  --format 'value(timestamp, resource.labels.service_name, jsonPayload.message)'
```

次の順の処理を追えます。非同期で処理するため、順番は前後することがあります。

| サービス | `message` |
|---|---|
| application-api | `コントローラーの処理を開始します` |
| application-api | `コントローラーの処理を終了します` (処理時間 `durationMs`) |
| application-api | `通知送信` (gRPC の呼び出しが成功。通知ごとに出力) |
| notification-service | `通知を受け付けました` |
| notification-service | `通知送信` |

- リクエストに `traceparent` ヘッダー (W3C Trace Context) があれば、そのトレース ID を引き継ぎます。なければ、新しい ID を発行します。
- ログには `logging.googleapis.com/trace` も出力します。Cloud Logging が、ログをトレースに関連付けるための項目です。
- **Cloud Trace にスパンは送信していません。** 処理の区間ごとの時間を画面で見ることはできません。
- 起動時のログや、HTTP のリクエストと関係のないログには、トレース ID がないことがあります。
- Cloud Run 上でのログの出力と関連付けは、デプロイ後に確認してください。

## application-api を公開する場合 (任意)

既定は非公開です。公開は、必要な場合に自分で明示的に行います。

> **注意:** application-api には認証がありません。公開すると、URL を知っている人は誰でも DB に書き込めます。インスタンスが動き続けると、インスタンスベースの課金では費用も増えます。レート制限もありません。

```bash
gcloud run services add-iam-policy-binding application-api \
  --project "$PROJECT_ID" --region "$REGION" \
  --member allUsers --role roles/run.invoker
```

非公開に戻すには、次を実行します。

```bash
gcloud run services remove-iam-policy-binding application-api \
  --project "$PROJECT_ID" --region "$REGION" \
  --member allUsers --role roles/run.invoker
```

この設定は、以後のデプロイでも変わりません。組織のポリシー (ドメインで共有を制限する設定など) がある場合は、`allUsers` を追加できないことがあります。**notification-service は公開しないでください。**

## コストと制限

料金は変わるため、この文書には金額を書きません。最新の料金と無料枠は、公式のページで確認してください。

- [Cloud Run の料金](https://cloud.google.com/run/pricing)
- [Artifact Registry の料金](https://cloud.google.com/artifact-registry/pricing)

このサンプルは、非同期の通知が動く範囲で、費用を抑える設定にしています。

| 設定 | 内容 |
|---|---|
| 最小インスタンス | どちらも 0 (application-api は変更できる) |
| 最大インスタンス | どちらも 1 |
| CPU / メモリ | どちらも 1 / 512MiB (CPU の常時割り当てで指定できる最小値) |
| 起動時の CPU ブースト | どちらも無効。起動が遅くなる可能性がある |
| 古いイメージ | 2 つのイメージそれぞれ、新しい 3 バージョンを残して自動削除する |

- **両方のサービスが、インスタンスベースの課金 (CPU の常時割り当て) です。** リクエストがない時間も含めて、**インスタンスが存在する間は課金の対象**になります。
- **リクエスト単位の課金 (リクエストベース) にすれば、さらに安くなる可能性がありますが、採用していません。** 応答を返した後は CPU が制限されるため、どちらのサービスでも非同期の通知が遅れたり、失われたりする可能性があるためです。実際にどちらが安いかは、使い方と料金表によります。
- GitHub Actions の利用枠は、GitHub の契約によって異なります。

### 古いイメージの自動削除

- 削除の対象は `application-api` と `notification-service` のイメージだけです。残す数は、`deploy/artifact-cleanup-policy.json` の `keepCount` で変更し、`setup-gcp.sh` を再実行します。
- 削除は定期的なバックグラウンド処理のため、反映には 1 日程度かかることがあります。push の直後は、4 つ以上残っていることがあります。
- Cloud Run はデプロイ時にイメージを取り込み、**トラフィックを受け付けるリビジョン**が使っている間はコピーを保持します。新しいインスタンスの起動で、Artifact Registry からは取得しません。そのため、実行中のリビジョンは、元のイメージが削除されても影響を受けない仕組みです ([公式の説明](https://cloud.google.com/run/docs/deploying))。
- **古いリビジョンに戻せることは保証されません。** トラフィックを受け付けていないリビジョンは、上の保持の対象ではありません。戻す場合は、ワークフローの再実行か revert で、イメージを作り直してください。
- デプロイに失敗した実行が続くと、実行中のリビジョンのイメージが Artifact Registry からは削除されることがあります。その状態で、コンソールなどから同じイメージのまま設定を変更できるかは、確認していません。ワークフローは、毎回イメージを push してからデプロイします。
- 残すのは数の指定のため、常にリポジトリのサイズや費用が一定以下になる保証はありません。

参考: [クリーンアップポリシー](https://cloud.google.com/artifact-registry/docs/repositories/cleanup-policy)

### メモリ (application-api の 512MiB)

JVM は `Dockerfile` で、ヒープの上限を 40%、GC を SerialGC にするなど、512MiB 向けに設定しています。ローカル (arm64、`--memory=512m --cpus=1`) で、Go のコンテナに接続して確認した結果は次のとおりです。**Cloud Run (amd64) では確認していません。**

| 確認 | 結果 |
|---|---|
| 起動 | アプリケーションの起動は約 8 秒、`docker run` から最初の応答まで約 10 秒 |
| POST を 25,200 件 (一部は 80 並行) | すべて成功し、通知もすべて届いた。メモリの最大は 307MiB、OOM なし |
| ヒープ全体を実メモリに割り当てた状態 (最悪の場合の想定) | 同じ負荷で最大 441MiB。設定を 70% にすると起動中に OOM Kill、50% では上限の 512MiB に到達した |
| データを増やし続ける | 125,000 件以上を登録した時点で最大 388MiB、OOM なし。**ヒープを使い切った場合の動作は確認していない** |

上の表は、トレースの機能を追加する前の結果です。追加後は、ヒープ全体を実メモリに割り当てた状態で 25,000 件の POST を Docker の内部ネットワークから送り、すべて成功して、メモリは約 438MiB でした (上限への到達と OOM はなし)。

H2 のデータはヒープに増え続けます。ヒープが不足すると JVM を終了する設定のため、その場合はデータと未送信の通知が失われます。Cloud Run の起動時間は、上の値より長くなる可能性があります。依存関係や JVM の設定を変えた場合は、再び確認してください。

### application-api の最小インスタンス数

| 値 | 利点 | 欠点 |
|---|---|---|
| `0` (既定) | アイドル状態が続けばインスタンスがなくなり、費用を抑えられる | インスタンスがなくなると H2 のデータが消える。次のリクエストはコールドスタートで遅くなる。停止までに終わらない通知は失われる |
| `1` | 通常はインスタンスが残り、コールドスタートやアイドル停止が起きにくい | リクエストがなくても常に課金される。**データや通知を失わない保証にはならない** |

アイドル状態のインスタンスが残る時間は保証されません (最小インスタンスで維持しているもの以外は、最大 15 分です)。

変更するには、リポジトリ変数 `APPLICATION_API_MIN_INSTANCES` を設定して、ワークフローを再実行します。

### notification-service の最小インスタンス数

ワークフローでは `0` に固定しています (`--min-instances 0`)。

- インスタンスがない状態で呼び出すと、起動を待つ分だけ応答が遅くなります。起動が呼び出しの期限に間に合わないと、application-api 側では通知の失敗になります。
- Cloud Run の説明では、インスタンスを 1 から 0 にする判断は、リクエストを処理しているかどうかで行います。キューの未送信の通知はリクエストではないため、残っていても停止される可能性があると考えてください。
- アイドル状態のインスタンスは、いつでも停止される可能性があります (残る時間は最大 15 分で、下限の保証はありません)。インスタンスベースの課金は、キューを送り終えるまでインスタンスが残ることを保証しません。
- 停止までに送りきれなかった通知は失われます。実際の停止のタイミングは確認していません。
- `1` にすると、アイドルによる停止は起きにくくなりますが、常に課金されます。この場合も、インスタンスは再起動される可能性があり、通知を失わない保証にはなりません。変更する場合は、ワークフローの `--min-instances` を編集します。

### notification-service のキュー

| 項目 | 内容 (コードで固定。環境変数では変更できない) |
|---|---|
| 容量 | 100 件。件数だけの制限で、バイト数の上限はない |
| 送信 | 2 並行。1 件のタイムアウトは 5 秒。失敗してもログに残すだけで、再送しない |
| 満杯の場合 | 受け付けずに `RESOURCE_EXHAUSTED` を返す。application-api は再送しない |
| まとめて受け付ける場合 (`BatchSendNotifications`) | 1 回で 100 件まで。空きが足りない場合は 1 件も追加せずに `RESOURCE_EXHAUSTED` を返す |
| 停止中の場合 | 受け付けを止めた後は `UNAVAILABLE` を返す |
| 停止 (SIGTERM) | 処理中の gRPC を最大 3 秒待つ。キューの送信は SIGTERM から 8.5 秒で打ち切り (3 秒を含む)、その後の待ちは最大 0.5 秒 |

1 件の大きさは gRPC の受信の上限 (既定 4MB) まで許されるため、大きい `variables` が大量に届くと、理論上は 512MiB を超える可能性があります。

| ログの `message` | 意味 |
|---|---|
| `通知を受け付けました` | キューに追加した (送信はまだ) |
| `通知送信` | 仮実装の送信を実行した |
| `通知を受け付けられませんでした` | 満杯や停止中などで受け付けなかった。まとめて受け付ける場合も、通知ごとに出力する |
| `通知の送信に失敗しました` | 受け付けた後の送信に失敗した |
| `停止までに送りきれなかった通知があります` / `通知を送りきれませんでした` | 停止で打ち切った。件数と、通知ごとの状態 (`queued` / `sending`) を出力する。`sending` は送信できた可能性もある |
| `通知の送信を停止しました` (`unsentCount` が 0) | 停止までに未送信がなくなった |

受け付けと送信は、`targetId` で突き合わせます。2 つのログの順序は、前後することがあります。インスタンスが異常終了した場合は、失われた通知のログも残りません。

参考: [インスタンスの自動スケーリング](https://cloud.google.com/run/docs/about-instance-autoscaling)、[コンテナの実行時の契約](https://cloud.google.com/run/docs/container-contract)、[課金の設定](https://cloud.google.com/run/docs/configuring/billing-settings)

### 制限

- **データは永続化されません。** H2 はインメモリ DB です。デプロイ、再起動、スケールダウンでデータは消え、申し込み ID は 1 から振り直されます。
- **最大インスタンス 1 は、厳密な保証ではありません。** Cloud Run は、一時的に上限を超えてインスタンスを起動することがあります。デプロイの切り替え中は、新旧のインスタンスが同時に動くこともあります。その場合、インスタンスごとにデータが異なります。
- **通知は失われる可能性があります。** インスタンスベースの課金にすると、応答後も CPU が使えますが、配信は保証されません。**どちらのサービスにも、再送の仕組みはありません。** 停止時は、SIGTERM の 10 秒後に強制終了されます。
  - application-api: 停止時は、処理中のリクエストを最大 2 秒、非同期の通知を最大 6 秒待ちます (`application.yml`)。通知がたまっていると、送りきれません。ローカルで大量の POST を送っている最中に停止した確認では、停止は 8.0 秒で終わりましたが、通知の失敗のログが 326 件出ました。
  - notification-service: キューはメモリ上にしかありません。インスタンスが異常終了した場合 (メモリ不足を含む) や、停止までに送りきれなかった場合、残りの通知は失われます。
  - 確実に届けるには、永続化されたキューや Transactional Outbox などが必要です。
- **成功の応答は、送信の保証ではありません。** notification-service が受け付けた後に送信に失敗しても、application-api には伝わりません。
- **キューは、インスタンスごとに独立しています。** インスタンス間で共有せず、他のインスタンスが引き継ぐこともありません。最大インスタンスは 1 ですが、デプロイの切り替え中などは複数になることがあります。また、2 並行で送信するため、受け付けた順に送信される保証はありません。
- **コールドスタートの影響を受けます。** notification-service の起動に時間がかかると、受け付けの呼び出しが期限切れになることがあります。その場合は、`NOTIFICATION_GRPC_DEADLINE` を、停止時の待ち時間 (6 秒) より短い範囲で長くします。範囲内で足りない場合は、notification-service の最小インスタンス数を 1 以上にします。
- **通知の送付は仮実装です。** notification-service は、受け付けた内容をログに出力します。通知の内容 (可変文言を含む) と対象の ID は、両方のサービスのログに残る場合があります。実データを扱う前に、見直してください。
- **監視とアラートは設定していません。** 通知の失敗は、ログで確認します。

## 運用

### 以前のバージョンに戻す

GitHub の Actions で、戻したいコミットの実行を **Re-run all jobs** するか、`main` で変更を revert して push します。再実行できる期間には、GitHub の制限があります。両方のサービスがデプロイし直され、H2 のデータは消えます。

コンソールなどでトラフィックを特定のリビジョンに固定した場合は、以後のデプロイにトラフィックが流れません。次のコマンドで、固定を解除します。

```bash
gcloud run services update-traffic <サービス名> --project "$PROJECT_ID" --region "$REGION" --to-latest
```

### うまくいかない場合

| 症状 | 確認すること |
|---|---|
| デプロイがスキップになる | 実行したブランチが `main` か。4 つの必須の変数を、Variables に登録したか |
| 認証のステップで失敗する、`iam.serviceAccounts.getAccessToken` が拒否される | 変数の値。設定直後は数分待つ。リポジトリを作り直した場合や移管した場合は、数値 ID が変わる (下を参照) |
| `Cannot read Cloud Run service` | `setup-gcp.sh` が最後まで成功したか。`GCP_REGION` が、実行時の `--region` と同じか |
| application-api のログに `PERMISSION_DENIED` や `UNAUTHENTICATED` が出る | notification-service に、`application-api-runtime` の `roles/run.invoker` があるか (`setup-gcp.sh` を再実行する) |
| application-api のログに `DEADLINE_EXCEEDED` が出る | `NOTIFICATION_GRPC_DEADLINE` を 6 秒より短い範囲で長くする。足りない場合は、notification-service の最小インスタンス数を 1 以上にする |
| application-api のログに `RESOURCE_EXHAUSTED` が出る | notification-service のキューが満杯の可能性がある。送信が遅れていないか、失敗していないかをログで確認する。拒否された通知は再送されない |
| ログにメモリの上限超過や `OutOfMemoryError` が出る | H2 のデータが増えていないか。メモリを増やす場合は、ワークフローの `--memory` を変更する (費用が増える) |
| `setup-gcp.sh` が API の有効化で失敗する | プロジェクト ID と、課金が有効かどうか |

数値 ID が変わった場合、スクリプトは既存のプロバイダーを上書きせずに停止します。`--provider-id` に新しい ID を指定して再実行し、`GCP_WORKLOAD_IDENTITY_PROVIDER` を更新してください。古いプロバイダーと、`github-deployer` に残る古い `roles/iam.workloadIdentityUser` の設定は、削除してください。

## 削除する

**専用のプロジェクトを使っている場合は、プロジェクトの削除が最も確実です。** プロジェクト内のすべてのリソースが削除されます。対象のプロジェクト ID を、よく確認してください。

```bash
gcloud projects delete "$PROJECT_ID"
```

プロジェクトを残す場合は、次の順に削除します (名前や ID を変えた場合は、置き換えてください)。

先に、GitHub のリポジトリ変数を削除します。削除すると、以後のデプロイはスキップになります。

```bash
# Cloud Run のサービス
gcloud run services delete application-api --project "$PROJECT_ID" --region "$REGION"
gcloud run services delete notification-service --project "$PROJECT_ID" --region "$REGION"

# Artifact Registry のリポジトリ (イメージも削除される)
gcloud artifacts repositories delete spring-event-sample --project "$PROJECT_ID" --location "$REGION"

# デプロイ用 SA のプロジェクトの権限 (SA を削除する前に外す)
gcloud projects remove-iam-policy-binding "$PROJECT_ID" \
  --member "serviceAccount:github-deployer@${PROJECT_ID}.iam.gserviceaccount.com" \
  --role roles/run.developer --condition None

# サービスアカウント
gcloud iam service-accounts delete "github-deployer@${PROJECT_ID}.iam.gserviceaccount.com" --project "$PROJECT_ID"
gcloud iam service-accounts delete "application-api-runtime@${PROJECT_ID}.iam.gserviceaccount.com" --project "$PROJECT_ID"
gcloud iam service-accounts delete "notification-runtime@${PROJECT_ID}.iam.gserviceaccount.com" --project "$PROJECT_ID"

# Workload Identity プール (プロバイダーも削除される)
gcloud iam workload-identity-pools delete spring-event-sample-github --project "$PROJECT_ID" --location global
```

- 削除したプールは、30 日間は復元できる状態で残り、同じ ID では新しく作れません。この期間に `setup-gcp.sh` を再実行すると、プールを復元します。
- 有効にした API は、そのままにしています。
- 費用が発生し続けていないことを、請求の画面で確認してください。
