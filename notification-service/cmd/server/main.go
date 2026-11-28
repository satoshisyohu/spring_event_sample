// Command server は通知を受け付ける gRPC サーバー。
package main

import (
	"context"
	"fmt"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"strconv"
	"syscall"
	"time"

	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/logging"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/server"
)

const (
	// Java のアプリケーションが 8080 を使うため、手元では 8081 にする
	defaultPort = "8081"
)

const (
	// キューに保持する通知の上限
	queueCapacity = 100
	// 並行して送信するワーカーの数
	workers = 2
	// 1件の送信のタイムアウト
	sendTimeout = 5 * time.Second
)

// Cloud Run は SIGTERM の 10 秒後に強制終了するため、停止の処理は合計で 9 秒以内にする。
// キューの送信は gRPC の停止中も続くため、停止に時間がかかっても進む。
const (
	// 処理中の gRPC のリクエストを待つ時間。受け付けはすぐ終わるため短くする。
	// ヘルスチェックの Watch が接続されていると、この時間を使い切る
	grpcStopTimeout = 3 * time.Second
	// SIGTERM から、キューの送信を打ち切るまでの時間。gRPC の停止にかかった時間を含む
	drainDeadline = 8500 * time.Millisecond
	// 打ち切った後に、ワーカーの終了を待つ時間
	abortGrace = 500 * time.Millisecond
)

// shutdownBudget は停止の時間配分。
type shutdownBudget struct {
	grpcStop time.Duration
	drain    time.Duration
}

type config struct {
	port       string
	reflection bool
}

// loadConfig は環境変数から設定を読み込む。
func loadConfig(getenv func(string) string) (config, error) {
	cfg := config{port: defaultPort}
	if v := getenv("PORT"); v != "" {
		cfg.port = v
	}
	if v := getenv("ENABLE_REFLECTION"); v != "" {
		enabled, err := strconv.ParseBool(v)
		if err != nil {
			return config{}, fmt.Errorf("ENABLE_REFLECTION must be a boolean: %q", v)
		}
		cfg.reflection = enabled
	}
	return cfg, nil
}

func main() {
	// プロジェクト ID は、ログをトレースに関連付ける場合に使う。手元では指定しなくてよい
	logger := logging.New(os.Stdout, os.Getenv("GOOGLE_CLOUD_PROJECT"))
	if err := run(logger); err != nil {
		logger.Error("サーバーが異常終了しました", slog.String("error", err.Error()))
		os.Exit(1)
	}
}

func run(logger *slog.Logger) error {
	cfg, err := loadConfig(os.Getenv)
	if err != nil {
		return err
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGTERM, os.Interrupt)
	defer stop()
	// 停止を始めたらシグナルの扱いを元に戻し、2回目のシグナルで即座に終了できるようにする
	context.AfterFunc(ctx, stop)

	lis, err := net.Listen("tcp", ":"+cfg.port)
	if err != nil {
		return fmt.Errorf("listen: %w", err)
	}

	queue := notification.NewMemoryQueue(queueCapacity)
	dispatcher := notification.NewDispatcher(queue, notification.NewLogSender(logger), logger,
		notification.DispatcherConfig{Workers: workers, SendTimeout: sendTimeout, AbortGrace: abortGrace},
	)
	service := notification.NewService(queue, logger)
	srv := server.New(service, logger, server.Options{Reflection: cfg.reflection})

	logger.Info("サーバーを起動しました",
		slog.String("address", lis.Addr().String()),
		slog.Bool("reflection", cfg.reflection),
	)
	return serve(ctx, lis, srv, dispatcher, shutdownBudget{grpcStop: grpcStopTimeout, drain: drainDeadline})
}

// serve は ctx が終了するまでリクエストを受け付けて、通知を送信する。
// 停止する場合は、gRPC を停止してからキューを閉じ、残りの通知を送信する。
// この順にすると、停止中に処理しているリクエストの通知も受け付けて送信できる。
func serve(
	ctx context.Context, lis net.Listener, srv *server.Server, dispatcher *notification.Dispatcher,
	budget shutdownBudget,
) error {
	signaled := make(chan time.Time, 1)
	stopWatching := context.AfterFunc(ctx, func() { signaled <- time.Now() })
	defer stopWatching()

	dispatcher.Start()
	runErr := srv.Run(ctx, lis, budget.grpcStop)

	// 期限は停止の指示の時点から数える。サーバーの異常終了の場合は現在から数える
	stoppingAt := time.Now()
	select {
	case stoppingAt = <-signaled:
	default:
	}
	drainCtx, cancel := context.WithDeadline(context.Background(), stoppingAt.Add(budget.drain))
	defer cancel()
	dispatcher.Shutdown(drainCtx)

	return runErr
}
