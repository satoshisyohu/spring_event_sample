# 実装ルール

すべてのリポジトリに共通するルール (CM、EC) は、`springboot-dev` プラグインの `common-rules.md` と `external-calls.md` にあります。本書には、本リポジトリだけのルールを書きます。

| ID | ルール | 検証手段 |
|---|---|---|
| C-01 | メソッドとコンストラクタの引数には、`@NotNull final` を明示する | Checkstyle |

## C-01 引数に `@NotNull final` を明示する

```java
public ApplicationForm apply(
        @NotNull final EligibilityContext context,
        @NotNull final String operator,
        @NotNull final LocalDateTime now) {
```

`@NotNull` は `jakarta.validation.constraints.NotNull` を使います。

次の場合は、書き方が異なります。

| 対象 | 書き方 | 理由 |
|---|---|---|
| null を受け取る引数 | `@Nullable final` (`org.jspecify.annotations.Nullable`) | `@NotNull` では事実と異なるため |
| `int` などのプリミティブ型 | `final` だけ | null にならないため |
| インターフェースのメソッド | `@NotNull` だけ | 本体がなく、`final` に効果がないため |
| record の項目、ラムダ式の引数 | 対象外 | record の項目には `final` を書けないため。ラムダ式は簡潔さを優先するため |

`@NotNull` を付けるだけでは、通常のメソッドの呼び出しで null は検査されません。実行時に検査する場合は、`Objects.requireNonNull` などを使います。

Lombok が生成するコンストラクタ (`@RequiredArgsConstructor` など) は、C-01 の対象外です。

## 共通ルールの検証手段

| ID | 内容 | 検証手段 |
|---|---|---|
| CM-01 | コンストラクタインジェクションだけを使う | ArchUnit |
| CM-02 | 依存は 5 個まで | ArchUnit |
| CM-03 | パッケージの循環依存を作らない | ArchUnit |
| CM-04 | Lombok を使う | Checkstyle (`LoggerFactory` の直接利用だけ)、レビュー |
| CM-11 | 現在時刻は `Clock` から取得する | ArchUnit |
| EC-05 | リトライは `adapter` だけで行う | ArchUnit |
| そのほか | | レビュー |
