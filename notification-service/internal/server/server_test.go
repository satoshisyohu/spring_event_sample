package server_test

import (
	"context"
	"io"
	"log/slog"
	"net"
	"slices"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/credentials/insecure"
	healthpb "google.golang.org/grpc/health/grpc_health_v1"
	reflectionpb "google.golang.org/grpc/reflection/grpc_reflection_v1"
	"google.golang.org/grpc/status"
	"google.golang.org/grpc/test/bufconn"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/server"
)

const serviceName = "notification.v1.NotificationService"

// fakeService は SendNotification で関数を実行するサービス。
type fakeService struct {
	notificationv1.UnimplementedNotificationServiceServer
	handle func(context.Context) error
}

func (f *fakeService) SendNotification(
	ctx context.Context, _ *notificationv1.SendNotificationRequest,
) (*notificationv1.SendNotificationResponse, error) {
	if err := f.handle(ctx); err != nil {
		return nil, status.FromContextError(err).Err()
	}
	return &notificationv1.SendNotificationResponse{}, nil
}

var succeed = func(context.Context) error { return nil }

// start はプロセス内でサーバーを起動する。stop は停止を指示し、done は Run の戻り値を返す。
func start(
	t *testing.T, handle func(context.Context) error, opts server.Options, shutdownTimeout time.Duration,
) (conn *grpc.ClientConn, stop context.CancelFunc, done <-chan error) {
	t.Helper()

	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	srv := server.New(&fakeService{handle: handle}, logger, opts)
	lis := bufconn.Listen(1024 * 1024)

	ctx, cancel := context.WithCancel(context.Background())
	t.Cleanup(cancel)
	result := make(chan error, 1)
	go func() { result <- srv.Run(ctx, lis, shutdownTimeout) }()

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

	return conn, cancel, result
}

func testContext(t *testing.T) context.Context {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	t.Cleanup(cancel)
	return ctx
}

func waitStopped(t *testing.T, done <-chan error) {
	t.Helper()
	select {
	case err := <-done:
		if err != nil {
			t.Errorf("Run: %v", err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("サーバーが停止しない")
	}
}

func TestHealth(t *testing.T) {
	conn, _, _ := start(t, succeed, server.Options{}, time.Second)
	client := healthpb.NewHealthClient(conn)

	tests := []struct {
		name       string
		service    string
		wantCode   codes.Code
		wantStatus healthpb.HealthCheckResponse_ServingStatus
	}{
		{name: "サーバー全体", service: "", wantStatus: healthpb.HealthCheckResponse_SERVING},
		{name: "通知サービス", service: serviceName, wantStatus: healthpb.HealthCheckResponse_SERVING},
		{name: "未登録のサービス", service: "unknown", wantCode: codes.NotFound},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			res, err := client.Check(testContext(t), &healthpb.HealthCheckRequest{Service: tt.service})

			if code := status.Code(err); code != tt.wantCode {
				t.Fatalf("code = %v, want %v", code, tt.wantCode)
			}
			if got := res.GetStatus(); got != tt.wantStatus {
				t.Errorf("status = %v, want %v", got, tt.wantStatus)
			}
		})
	}
}

func TestReflection(t *testing.T) {
	tests := []struct {
		name     string
		enabled  bool
		wantCode codes.Code
	}{
		{name: "有効", enabled: true, wantCode: codes.OK},
		{name: "無効", enabled: false, wantCode: codes.Unimplemented},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			conn, _, _ := start(t, succeed, server.Options{Reflection: tt.enabled}, time.Second)

			stream, err := reflectionpb.NewServerReflectionClient(conn).ServerReflectionInfo(testContext(t))
			if err != nil {
				t.Fatalf("ServerReflectionInfo: %v", err)
			}
			// 無効な場合は Send が EOF になることがあるため、結果は Recv で確認する
			_ = stream.Send(&reflectionpb.ServerReflectionRequest{
				MessageRequest: &reflectionpb.ServerReflectionRequest_ListServices{},
			})
			res, err := stream.Recv()

			if code := status.Code(err); code != tt.wantCode {
				t.Fatalf("code = %v, want %v", code, tt.wantCode)
			}
			if !tt.enabled {
				return
			}
			var names []string
			for _, s := range res.GetListServicesResponse().GetService() {
				names = append(names, s.GetName())
			}
			if !slices.Contains(names, serviceName) {
				t.Errorf("services = %v, want %s", names, serviceName)
			}
		})
	}
}

func TestShutdown(t *testing.T) {
	tests := []struct {
		name            string
		shutdownTimeout time.Duration
		// release が true の場合は、停止の指示後に処理中のリクエストを完了させる
		release  bool
		wantCode codes.Code
	}{
		{name: "処理中のリクエストの完了を待つ", shutdownTimeout: 5 * time.Second, release: true, wantCode: codes.OK},
		{name: "待ち時間を超えたら打ち切る", shutdownTimeout: 100 * time.Millisecond, wantCode: codes.Unavailable},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			started := make(chan struct{})
			release := make(chan struct{})
			handle := func(ctx context.Context) error {
				close(started)
				select {
				case <-release:
					return nil
				case <-ctx.Done():
					return ctx.Err()
				}
			}
			conn, stop, done := start(t, handle, server.Options{}, tt.shutdownTimeout)
			ctx := testContext(t)

			callErr := make(chan error, 1)
			go func() {
				_, err := notificationv1.NewNotificationServiceClient(conn).
					SendNotification(ctx, &notificationv1.SendNotificationRequest{})
				callErr <- err
			}()
			select {
			case <-started:
			case <-ctx.Done():
				t.Fatal("リクエストが届かない")
			}

			stop()

			if tt.release {
				select {
				case err := <-done:
					t.Fatalf("処理中のリクエストを待たずに停止した: %v", err)
				case <-time.After(100 * time.Millisecond):
				}
				close(release)
			}

			if err := <-callErr; status.Code(err) != tt.wantCode {
				t.Errorf("code = %v, want %v (%v)", status.Code(err), tt.wantCode, err)
			}
			waitStopped(t, done)
		})
	}
}

// ctx を無視するハンドラーがあっても、後に続くキューの送信の時間を使わないように、待ち時間で戻る。
func TestShutdownDoesNotWaitForStuckHandler(t *testing.T) {
	started := make(chan struct{})
	release := make(chan struct{})
	t.Cleanup(func() { close(release) })
	handle := func(context.Context) error {
		close(started)
		<-release
		return nil
	}
	conn, stop, done := start(t, handle, server.Options{}, 100*time.Millisecond)
	ctx := testContext(t)
	go func() {
		_, _ = notificationv1.NewNotificationServiceClient(conn).
			SendNotification(ctx, &notificationv1.SendNotificationRequest{})
	}()
	select {
	case <-started:
	case <-ctx.Done():
		t.Fatal("リクエストが届かない")
	}

	stop()

	waitStopped(t, done)
}

// Watch は終わらないストリームのため、待ち時間を超えたら打ち切る必要がある。
func TestShutdownNotifiesHealthWatcher(t *testing.T) {
	conn, stop, done := start(t, succeed, server.Options{}, 500*time.Millisecond)

	stream, err := healthpb.NewHealthClient(conn).Watch(testContext(t), &healthpb.HealthCheckRequest{})
	if err != nil {
		t.Fatalf("Watch: %v", err)
	}
	res, err := stream.Recv()
	if err != nil || res.GetStatus() != healthpb.HealthCheckResponse_SERVING {
		t.Fatalf("Recv = %v, %v", res, err)
	}

	stop()

	res, err = stream.Recv()
	if err != nil || res.GetStatus() != healthpb.HealthCheckResponse_NOT_SERVING {
		t.Errorf("Recv = %v, %v, want NOT_SERVING", res, err)
	}
	waitStopped(t, done)
}

func TestRunWithCanceledContext(t *testing.T) {
	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	srv := server.New(&fakeService{handle: succeed}, logger, server.Options{})
	ctx, cancel := context.WithCancel(context.Background())
	cancel()

	if err := srv.Run(ctx, bufconn.Listen(1024), time.Second); err != nil {
		t.Errorf("Run: %v", err)
	}
}
