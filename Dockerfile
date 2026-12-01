# syntax=docker/dockerfile:1
# application-api (Java) のイメージ。ビルドコンテキストはリポジトリのルート。
# protoc の公式バイナリは glibc が必要なため、Alpine ではなく Ubuntu (noble) ベースを使う。

FROM eclipse-temurin:17-jdk-noble AS build
WORKDIR /workspace

# 依存関係の取得は、ソースより先に別レイヤーで行う (ソースだけの変更では再取得しない)。
COPY gradlew settings.gradle build.gradle ./
COPY gradle/ gradle/
# 解決できる構成をすべてダウンロードする (protoc と gRPC の Java プラグインの構成を含む)。
RUN printf '%s\n' \
      'allprojects {' \
      '    tasks.register("resolveDependencies") {' \
      '        doLast {' \
      '            configurations.findAll { it.canBeResolved }.each { c ->' \
      '                c.incoming.artifactView { lenient(true) }.files.files' \
      '            }' \
      '        }' \
      '    }' \
      '}' > /tmp/resolve-dependencies.gradle \
    && ./gradlew --no-daemon --init-script /tmp/resolve-dependencies.gradle resolveDependencies

# Gradle は proto/ から gRPC のコードを生成する。
COPY proto/ proto/
COPY src/ src/
# テストは CI で実行するため、ここでは実行しない。
RUN ./gradlew --no-daemon bootJar \
    && mv build/libs/*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination extracted


FROM eclipse-temurin:17-jre-noble
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app

# 変更の少ないレイヤーから順にコピーする。ファイルの所有者は root で、実行ユーザーは書き換えられない。
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

# 512MiB のコンテナで動かすための設定。ヒープ以外 (クラス情報、JIT のコード、スレッドなど) にも
# 200MiB 以上を使うため、ヒープの上限は 40% にする。ヒープ全体を実メモリに割り当てた負荷試験では、
# 70% は起動中に OOM Kill、50% はメモリの上限に到達した。変更する場合は、再び確認する。
#   UseSerialGC: 1 CPU と小さいヒープ向けの、追加のメモリが少ない GC
#   Xss / ReservedCodeCacheSize: スレッドと JIT のコードが使うメモリの上限を抑える
#   ExitOnOutOfMemoryError: ヒープが不足したらプロセスを終了し、インスタンスを作り直させる
# MALLOC_ARENA_MAX: スレッド数に応じて glibc のネイティブメモリが増えるのを抑える。
# H2 コンソールは、コンテナでは既定で無効にする。
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=40 -XX:+UseSerialGC -Xss512k -XX:ReservedCodeCacheSize=64m -XX:+ExitOnOutOfMemoryError" \
    MALLOC_ARENA_MAX="2" \
    SPRING_H2_CONSOLE_ENABLED="false"

USER 10001:10001
EXPOSE 8080
# exec 形式にして java を PID 1 にし、Cloud Run の SIGTERM を直接受け取る。
ENTRYPOINT ["java", "-jar", "app.jar"]
