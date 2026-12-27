# 設計ルール

API を設計するときのルールです。層の責務と依存は、[architecture/index.md](architecture/index.md) を参照してください。

| ID | ルール | 検証手段 |
|---|---|---|
| D-01 | 適格判定と登録は DomainService で行い、トランザクションの開始と Publish はサービスで行う | レビュー (`@Transactional` の位置は A-05) |
| D-02 | イベントは起きた事実を表し、通知の ID や内容を持たせない | レビュー |
| D-03 | イベントには、値か不変のドメインのオブジェクトを渡す。JPA の Entity と個人情報は渡さない | レビュー (Entity は A-06) |
| D-04 | 通知などの外部への送信は、コミット後に別スレッドで行い、失敗しても登録に影響させない | 結合テスト |
| D-05 | 例外は `ApiExceptionHandler` で `ErrorResponseDto` に変換する。5xx の原因は返さず、ログだけに残す | `ApiExceptionHandlerTest` |
| D-06 | 外部サービスの 1 回の呼び出しは、停止時の待ち時間 (6 秒) より短いタイムアウトにする。再送の途中で停止した依頼は、失われることを許容する | レビュー |
| D-07 | 形式の検証 (必須、桁数、範囲) は `controller` で `@Valid` を使って行う。業務のルールは `domain` で判定する | レビュー |
| D-08 | 業務の例外は `domain` に置き、`BusinessException` を継承する。`domain` は HTTP を知らない。ステータスへの変換は `ApiExceptionHandler` で行う | ArchUnit、レビュー |

## エラーのレスポンス

`errorCode` で種類を、`errorMessage` で説明を返します。呼び出し元は `errorCode` で処理を分けるため、公開した値は変えません。

| 状況 | ステータス | `errorCode` |
|---|---|---|
| 入力の形式の誤り | 400 | `BAD_REQUEST` |
| 対象のデータがない | 404 | `APPLICATION_FORM_NOT_FOUND` など、対象ごとの値 |
| 状態の矛盾 (処理済みなど) | 409 | 業務の例外ごとの値 |
| そのほかの Spring MVC の例外 | 例外が決めるステータス | ステータスの名前 (`METHOD_NOT_ALLOWED` など) |
| 想定外の例外 | 500 | `SYSTEM_ERROR` |

422 は使いません。

イベントと通知の詳細な手順は、[spring-event スキル](../.claude/skills/spring-event/SKILL.md) を参照してください。
