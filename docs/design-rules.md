# 設計ルール

API を設計するときのルールです。層の責務と依存は、[architecture/index.md](architecture/index.md) を参照してください。

| ID | ルール | 検証手段 |
|---|---|---|
| D-01 | 適格判定と登録は DomainService で行い、トランザクションの開始と Publish はサービスで行う | レビュー (`@Transactional` の位置は A-05) |
| D-02 | イベントは起きた事実を表し、通知の ID や内容を持たせない | レビュー |
| D-03 | イベントには、値か不変のドメインのオブジェクトを渡す。JPA の Entity と個人情報は渡さない | レビュー (Entity は A-06) |
| D-04 | 通知などの外部への送信は、コミット後に別スレッドで行い、失敗しても登録に影響させない | 結合テスト |
| D-05 | 例外は `ApiExceptionHandler` で `ErrorResponseDto` に変換する。5xx の原因は返さず、ログだけに残す | `ApiExceptionHandlerTest` |
| D-06 | 外部サービスの呼び出しには、タイムアウトを設定する。合計は、停止時の待ち時間 (6 秒) より短くする | レビュー |

イベントと通知の詳細な手順は、[spring-event スキル](../.claude/skills/spring-event/SKILL.md) を参照してください。
