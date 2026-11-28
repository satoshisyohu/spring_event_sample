// Package server は gRPC サーバーの組み立てと起動、停止を行う。
package server

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"time"

	"go.opentelemetry.io/contrib/instrumentation/google.golang.org/grpc/otelgrpc"
	"go.opentelemetry.io/otel/propagation"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	"google.golang.org/grpc"
	"google.golang.org/grpc/health"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
	"google.golang.org/grpc/reflection"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
)

// Server は gRPC サーバーとヘルスチェックをまとめたもの。
type Server struct {
	grpc   *grpc.Server
	health *health.Server
	logger *slog.Logger
}

// Options はサーバーの設定。
type Options struct {
	// Reflection が true の場合は、サーバーリフレクションを有効にする
	Reflection bool
}

// New は service とヘルスチェックを登録した Server を返す。
// TLS は Cloud Run が終端するため、平文 (h2c) で待ち受ける。
func New(service notificationv1.NotificationServiceServer, logger *slog.Logger, opts Options) *Server {
	// 呼び出し元の traceparent を引き継ぐ。ない場合は新しいトレース ID を発行する。
	// ログの紐づけだけに使うため、エクスポーターは設定せず、スパンは送信しない
	grpcServer := grpc.NewServer(grpc.StatsHandler(otelgrpc.NewServerHandler(
		otelgrpc.WithTracerProvider(sdktrace.NewTracerProvider()),
		otelgrpc.WithPropagators(propagation.TraceContext{}),
	)))
	notificationv1.RegisterNotificationServiceServer(grpcServer, service)

	// 空文字はサーバー全体の状態を表し、初期状態で SERVING になる
	healthServer := health.NewServer()
	healthServer.SetServingStatus(
		notificationv1.NotificationService_ServiceDesc.ServiceName,
		healthpb.HealthCheckResponse_SERVING,
	)
	healthpb.RegisterHealthServer(grpcServer, healthServer)

	if opts.Reflection {
		reflection.Register(grpcServer)
	}

	return &Server{grpc: grpcServer, health: healthServer, logger: logger}
}

// Run は lis で待ち受け、ctx が終了したら停止する。
// 処理中のリクエストは shutdownTimeout まで待ち、超えた場合は接続を打ち切って戻る。
func (s *Server) Run(ctx context.Context, lis net.Listener, shutdownTimeout time.Duration) error {
	serveErr := make(chan error, 1)
	go func() { serveErr <- s.grpc.Serve(lis) }()

	select {
	case err := <-serveErr:
		return fmt.Errorf("serve: %w", err)
	case <-ctx.Done():
	}

	s.logger.Info("サーバーを停止します")
	s.shutdown(shutdownTimeout)
	// Serve を始める前に停止した場合は ErrServerStopped が返る
	if err := <-serveErr; err != nil && !errors.Is(err, grpc.ErrServerStopped) {
		return fmt.Errorf("serve: %w", err)
	}
	s.logger.Info("サーバーを停止しました")
	return nil
}

func (s *Server) shutdown(timeout time.Duration) {
	s.health.Shutdown() // すべてのサービスを NOT_SERVING にする

	stopped := make(chan struct{})
	go func() {
		s.grpc.GracefulStop()
		close(stopped)
	}()

	timer := time.NewTimer(timeout)
	defer timer.Stop()

	select {
	case <-stopped:
	case <-timer.C:
		// ヘルスチェックの Watch のような、終わらないストリームもここで打ち切る
		s.logger.Warn("停止の待ち時間を超えたため、強制的に停止します", slog.Duration("timeout", timeout))
		// Stop は接続を閉じて戻る。GracefulStop は処理中のハンドラーの終了を待ち続けるため、待たない
		s.grpc.Stop()
	}
}
