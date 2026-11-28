package main

import (
	"context"
	"io"
	"log/slog"
	"net"
	"sync"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/credentials/insecure"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
	"google.golang.org/grpc/status"
	"google.golang.org/grpc/test/bufconn"
	"google.golang.org/protobuf/types/known/timestamppb"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/server"
)

func TestShutdownBudgetFitsInCloudRunLimit(t *testing.T) {
	if total := drainDeadline + abortGrace; total > 9*time.Second {
		t.Errorf("停止の合計 = %v, want 9秒以内", total)
	}
	// gRPC の停止で時間を使い切っても、キューの送信の時間が残る
	if rest := drainDeadline - grpcStopTimeout; rest < 5*time.Second {
		t.Errorf("gRPC の停止後に残る時間 = %v, want 5秒以上", rest)
	}
}

type countingSender struct {
	delay time.Duration

	mu   sync.Mutex
	sent int
}

func (s *countingSender) Send(ctx context.Context, _ notification.Notification) error {
	select {
	case <-time.After(s.delay):
	case <-ctx.Done():
		return ctx.Err()
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	s.sent++
	return nil
}

func (s *countingSender) count() int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.sent
}

// gatedQueue は、追加を release まで止められるキュー。ctx は無視する。
type gatedQueue struct {
	notification.Queue
	entered chan struct{}
	release chan struct{}
	result  chan error
}

func (q *gatedQueue) Enqueue(ctx context.Context, n notification.Notification) error {
	close(q.entered)
	<-q.release
	err := q.Queue.Enqueue(ctx, n)
	q.result <- err
	return err
}

type app struct {
	conn *grpc.ClientConn
	stop context.CancelFunc
	done <-chan error
}

// startApp はプロセス内で serve を起動する。
func startApp(t *testing.T, queue notification.Queue, sender notification.Sender, budget shutdownBudget) app {
	t.Helper()

	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	dispatcher := notification.NewDispatcher(queue, sender, logger,
		notification.DispatcherConfig{Workers: 1, SendTimeout: 5 * time.Second, AbortGrace: 100 * time.Millisecond},
	)
	srv := server.New(notification.NewService(queue, logger), logger, server.Options{})
	lis := bufconn.Listen(1024 * 1024)

	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(cancel)
	done := make(chan error, 1)
	go func() { done <- serve(ctx, lis, srv, dispatcher, budget) }()

	conn, err := grpc.NewClient("passthrough:///bufnet",
		grpc.WithContextDialer(func(ctx context.Context, _ string) (net.Conn, error) {
			return lis.DialContext(ctx)
		}),
		grpc.WithTransportCredentials(insecure.NewCredentials()),
	)
	if err != nil {
		t.Fatalf("NewClient: %v", err)
	}
	t.Cleanup(func() { _ = conn.Close() })

	return app{conn: conn, stop: cancel, done: done}
}

func (a app) send(ctx context.Context) error {
	_, err := notificationv1.NewNotificationServiceClient(a.conn).SendNotification(ctx,
		&notificationv1.SendNotificationRequest{
			NotificationId: "APPLICATION_ACCEPTED",
			TargetId:       "1",
			OccurredAt:     timestamppb.Now(),
		})
	return err
}

func (a app) wait(t *testing.T) {
	t.Helper()
	select {
	case err := <-a.done:
		if err != nil {
			t.Errorf("serve: %v", err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("停止しない")
	}
}

func testContext(t *testing.T) context.Context {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	t.Cleanup(cancel)
	return ctx
}

// Watch が接続されたままで gRPC の停止に時間がかかっても、キューの通知は送信する。
func TestServeDrainsQueueWhileHealthWatcherIsConnected(t *testing.T) {
	// 10件の送信には約500ミリ秒かかる
	sender := &countingSender{delay: 50 * time.Millisecond}
	budget := shutdownBudget{grpcStop: 300 * time.Millisecond, drain: 3 * time.Second}
	a := startApp(t, notification.NewMemoryQueue(10), sender, budget)
	ctx := testContext(t)

	watch, err := healthpb.NewHealthClient(a.conn).Watch(ctx, &healthpb.HealthCheckRequest{})
	if err != nil {
		t.Fatalf("Watch: %v", err)
	}
	if _, err := watch.Recv(); err != nil {
		t.Fatalf("Recv: %v", err)
	}
	for range 10 {
		if err := a.send(ctx); err != nil {
			t.Fatalf("send: %v", err)
		}
	}

	stoppedAt := time.Now()
	a.stop()
	a.wait(t)

	if got := sender.count(); got != 10 {
		t.Errorf("sent = %d, want 10", got)
	}
	if elapsed := time.Since(stoppedAt); elapsed >= budget.drain {
		t.Errorf("停止にかかった時間 = %v", elapsed)
	}
}

// 排出の期限は停止の指示から数えるため、gRPC の停止にかかった時間だけ送信の時間は短くなる。
func TestServeDrainDeadlineIncludesGRPCStop(t *testing.T) {
	sender := &countingSender{delay: time.Hour}
	budget := shutdownBudget{grpcStop: 400 * time.Millisecond, drain: 700 * time.Millisecond}
	a := startApp(t, notification.NewMemoryQueue(10), sender, budget)
	ctx := testContext(t)

	watch, err := healthpb.NewHealthClient(a.conn).Watch(ctx, &healthpb.HealthCheckRequest{})
	if err != nil {
		t.Fatalf("Watch: %v", err)
	}
	if _, err := watch.Recv(); err != nil {
		t.Fatalf("Recv: %v", err)
	}
	if err := a.send(ctx); err != nil {
		t.Fatalf("send: %v", err)
	}

	stoppedAt := time.Now()
	a.stop()
	a.wait(t)

	// 期限を gRPC の停止後から数えると、1.1秒以上かかる
	if elapsed := time.Since(stoppedAt); elapsed < budget.drain || elapsed >= budget.grpcStop+budget.drain {
		t.Errorf("停止にかかった時間 = %v, want %v 程度", elapsed, budget.drain)
	}
}

func TestServeRequestDuringShutdown(t *testing.T) {
	tests := []struct {
		name string
		// lateEnqueue が true の場合は、サーバーとキューの停止後に追加する
		lateEnqueue    bool
		wantCode       codes.Code
		wantEnqueueErr error
		wantSent       int
	}{
		{name: "停止を待つ間に受け付けた通知は送信する", wantCode: codes.OK, wantSent: 1},
		{
			name: "強制停止後の追加は失敗する", lateEnqueue: true,
			wantCode: codes.Unavailable, wantEnqueueErr: notification.ErrQueueClosed,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			queue := &gatedQueue{
				Queue:   notification.NewMemoryQueue(1),
				entered: make(chan struct{}),
				release: make(chan struct{}),
				result:  make(chan error, 1),
			}
			sender := &countingSender{}
			budget := shutdownBudget{grpcStop: time.Second, drain: 2 * time.Second}
			if tt.lateEnqueue {
				budget.grpcStop = 100 * time.Millisecond
			}
			a := startApp(t, queue, sender, budget)
			ctx := testContext(t)

			callErr := make(chan error, 1)
			go func() { callErr <- a.send(ctx) }()
			select {
			case <-queue.entered:
			case <-ctx.Done():
				t.Fatal("リクエストが届かない")
			}

			a.stop()
			if tt.lateEnqueue {
				a.wait(t) // ハンドラーが処理中でも停止する
				close(queue.release)
			} else {
				time.Sleep(100 * time.Millisecond) // GracefulStop の開始を待つ
				close(queue.release)
				a.wait(t)
			}

			if err := <-queue.result; err != tt.wantEnqueueErr {
				t.Errorf("Enqueue = %v, want %v", err, tt.wantEnqueueErr)
			}
			if err := <-callErr; status.Code(err) != tt.wantCode {
				t.Errorf("code = %v, want %v (%v)", status.Code(err), tt.wantCode, err)
			}
			if got := sender.count(); got != tt.wantSent {
				t.Errorf("sent = %d, want %d", got, tt.wantSent)
			}
		})
	}
}
