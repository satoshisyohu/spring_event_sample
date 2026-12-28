# 結合テストのルール

結合テスト (IT) は、Java と JUnit 6 で書きます。単体テストは、[unit-test-rules.md](unit-test-rules.md) を参照してください。

| ID | ルール | 検証手段 |
|---|---|---|
| IT-R01 | `src/integrationTest/java` に置き、クラス名の末尾は `IT` にする | レビュー |
| IT-R02 | `@SpringBootTest(webEnvironment = RANDOM_PORT)` で実際のポートを使って起動し、`RestTestClient` で呼び出す | レビュー |
| IT-R03 | DB は、`spring.datasource.url` でテストのクラスごとに分け、各テストの前に空にする | レビュー |
| IT-R04 | 外部サービスは、モックにせず、テスト用のサーバーに置き換える | レビュー |
| IT-R05 | 非同期の結果は Awaitility で待つ。`Thread.sleep` は使わない | レビュー |
| IT-R06 | テストを無効化しない (`@Disabled` など) | ゲート G3 |

- テストのメソッド名は、確認する内容を日本語で書きます。検証には AssertJ を使います。
- DB の日時はマイクロ秒に丸められるため、日時の比較には誤差を許します。
- 実行は `./gradlew integrationTest` です。
