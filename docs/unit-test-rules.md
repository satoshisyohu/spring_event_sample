# 単体テストのルール

単体テスト (UT) は、Groovy と [Spock](https://spockframework.org/) で書きます。結合テストは、[integration-test-rules.md](integration-test-rules.md) を参照してください。

| ID | ルール | 検証手段 |
|---|---|---|
| UT-01 | 新しいテストは、`src/test/groovy` に Spock の Specification として書く。クラス名の末尾は `Spec` にする | レビュー |
| UT-02 | 業務の判断とルールは、Spring を起動せず、コンストラクタで組み立ててテストする | レビュー |
| UT-03 | モックは Spock の `Mock()` と `Stub()` を使う。Spring の Bean を置き換える場合は `@SpringBean` を使う。Mockito は使わない | レビュー |
| UT-04 | 値だけが違うテストは、`where:` のデータテーブルにまとめる | レビュー |
| UT-05 | コミット後と非同期の動作は、`@SpringBootTest` でテストする。結果は `PollingConditions` などで待ち、`Thread.sleep` は使わない | レビュー |
| UT-06 | イベントを扱う処理は、正常、ロールバック、送信の失敗をテストする | レビュー |
| UT-07 | テストを無効化しない (`@Ignore`、`@PendingFeature` など) | ゲート G3 |
| UT-08 | 行カバレッジを、結合テストと合わせて 80% 以上にする | ゲート G3 |

- テストのメソッド名は、確認する内容を日本語の文字列で書きます。
- `src/test/java` には、JUnit で書いた以前のテストが残っています。既存のテストの修正はそのまま JUnit で行い、新しいテストは追加しません。
- 実行は `./gradlew test` です。
