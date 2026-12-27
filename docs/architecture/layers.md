# クラスの配置先

クラスを新しく作るときの配置先と命名です。層の責務と依存のルールは、[index.md](index.md) を参照してください。

| 作るもの | 配置先 | 命名の例 |
|---|---|---|
| API の入口 | `controller` | `ApplicationFormController` |
| サービスのインターフェース | `service` | `ApplicationFormService` |
| サービスの実装 | `service/impl` | `ApplicationFormServiceImpl` |
| 外部から情報を取得するインターフェース | `service` | `CustomerQuery` |
| 業務の判断をまとめるクラス | `domain/<対象の概念>` | `ApplicationFormDomainService` |
| ドメインのオブジェクト | `domain/<対象の概念>` | `ApplicationForm` (不変の record) |
| 保存先のインターフェース | `domain/<対象の概念>` | `ApplicationFormRepository` |
| 保存先の実装 | `adapter/repository` | `ApplicationFormRepositoryImpl` |
| Spring Data JPA のインターフェース | `adapter/repository` | `ApplicationFormJpaRepository` |
| JPA の Entity | `adapter/entity` | `ApplicationFormEntity` |
| 外部サービスとの接続 | `adapter/<接続先または方式>` | `RestApplicationFormAnalysisClient` |
| API のレスポンス | `dto` | `ApplicationFormResponseDto` |
