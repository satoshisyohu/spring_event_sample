# syntax=docker/dockerfile:1

# ビルドは実行環境のアーキテクチャで行い、対象のアーキテクチャ向けにクロスコンパイルする
# 1.27 系の最新のパッチを使う
FROM --platform=$BUILDPLATFORM golang:1.27-alpine AS build
WORKDIR /src

COPY go.mod go.sum ./
RUN go mod download

COPY . .
ARG TARGETOS
ARG TARGETARCH
RUN CGO_ENABLED=0 GOOS=$TARGETOS GOARCH=$TARGETARCH \
    go build -trimpath -ldflags="-s -w" -o /out/server ./cmd/server

FROM gcr.io/distroless/static-debian13:nonroot
COPY --from=build /out/server /server
# 数値で指定すると、実行環境が非 root であることを確認できる
USER 65532:65532
# Cloud Run は PORT を設定するため、手元で起動する場合の既定値は 8081
EXPOSE 8081
ENTRYPOINT ["/server"]
