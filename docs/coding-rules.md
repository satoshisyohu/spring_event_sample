# 実装ルール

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
