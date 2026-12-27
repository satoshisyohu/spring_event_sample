# アーキテクチャ

本リポジトリの層の構成と、必ず守るルールです。詳細は、「詳細ルール」の表の「読む条件」に当てはまる場合に読みます。

## 層の構成

パッケージは `com.example.springeventsample` を起点とします。

| 層 | 責務 | 依存してよい層 |
|---|---|---|
| `controller` | HTTP の受け付けと、例外からレスポンスへの変換 | `service`、`dto`、`domain` の業務の例外 |
| `service` | トランザクションの開始、イベントの Publish、レスポンスへの変換 | `domain`、`dto` |
| `domain` | 業務の判断とルール。保存先や送信先はインターフェースで表す | なし |
| `adapter` | DB、gRPC、REST など外部との接続。`domain` と `service` のインターフェースを実装する | `domain`、`service` |
| `dto` | API のレスポンスの形式 | `domain` |

## 必ず守ること

| ID | ルール | 検証手段 |
|---|---|---|
| A-01 | `domain` は、`controller`、`service`、`adapter`、`dto` に依存しない | ArchUnit |
| A-02 | `service` は、`adapter` と `controller` に依存しない | ArchUnit |
| A-03 | `controller` は、`domain` と `adapter` に直接依存しない。`domain` の業務の例外 (`BusinessException` を継承したクラス) だけは、ステータスに変換するため、依存してよい | ArchUnit |
| A-04 | `adapter` は、`controller` と `dto` に依存しない | ArchUnit |
| A-05 | `@Transactional` は、`service` だけに付ける | ArchUnit |
| A-06 | JPA の Entity は、`adapter` の外に渡さない | ArchUnit |

ArchUnit のテストは `ArchitectureTest` です。ルールを変更する場合は、テストも同じ PR で変更します。

`domain` で、Spring の `@Service` と `@Component` を使うことは認めます。

## 詳細ルール

| ファイル | 要点 | 読む条件 |
|---|---|---|
| [layers.md](layers.md) | クラスの配置先と命名 | クラスを新しく作るとき |
| [spring-event スキル](../../.claude/skills/spring-event/SKILL.md) | イベント、リスナー、通知の実装方法 | イベントまたは非同期処理を扱うとき |
