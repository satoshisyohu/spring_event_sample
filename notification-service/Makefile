# コード生成に使うプラグインのバージョン (固定)
# protoc-gen-go は go.mod の google.golang.org/protobuf と揃える
PROTOC_GEN_GO_VERSION      := v1.36.12
PROTOC_GEN_GO_GRPC_VERSION := v1.6.2

MODULE    := github.com/satoshisyohu/spring_event_sample/notification-service
PROTO_DIR := ../proto
PROTOS    := notification/v1/notification.proto
IMAGE     := notification-service

# プラグインの置き場所 (git と docker の対象外)
TOOLS_DIR := $(CURDIR)/.tools

.PHONY: generate tools test vet run build docker-build

# インストール済みのプラグインを上書きしないように、専用のディレクトリに入れる
tools:
	GOBIN="$(TOOLS_DIR)" go install google.golang.org/protobuf/cmd/protoc-gen-go@$(PROTOC_GEN_GO_VERSION)
	GOBIN="$(TOOLS_DIR)" go install google.golang.org/grpc/cmd/protoc-gen-go-grpc@$(PROTOC_GEN_GO_GRPC_VERSION)

generate: tools
	protoc -I $(PROTO_DIR) \
		--plugin=protoc-gen-go="$(TOOLS_DIR)/protoc-gen-go" \
		--plugin=protoc-gen-go-grpc="$(TOOLS_DIR)/protoc-gen-go-grpc" \
		--go_out=. --go_opt=module=$(MODULE) \
		--go-grpc_out=. --go-grpc_opt=module=$(MODULE) \
		$(PROTOS)

test:
	go test ./...

vet:
	go vet ./...

run:
	go run ./cmd/server

build:
	CGO_ENABLED=0 go build -trimpath -o bin/server ./cmd/server

docker-build:
	docker build -t $(IMAGE) .
