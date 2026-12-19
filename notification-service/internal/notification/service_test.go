package notification_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net"
	"reflect"
	"strings"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/credentials/insecure"
	"google.golang.org/grpc/status"
	"google.golang.org/grpc/test/bufconn"
	"google.golang.org/protobuf/types/known/timestamppb"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/logging"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
)

// fakeQueue は追加された通知を記録する。
type fakeQueue struct {
	notification.Queue
	err    error
	queued []notification.Notification
}

func (f *fakeQueue) Enqueue(_ context.Context, n notification.Notification) error {
	if f.err != nil {
		return f.err
	}
	f.queued = append(f.queued, n)
	return nil
}

func (f *fakeQueue) EnqueueAll(_ context.Context, ns []notification.Notification) error {
	if f.err != nil {
		return f.err
	}
	f.queued = append(f.queued, ns...)
	return nil
}

// newClient はプロセス内 (bufconn) でサービスを起動し、接続したクライアントを返す。
func newClient(t *testing.T, queue notification.Queue) notificationv1.NotificationServiceClient {
	t.Helper()

	lis := bufconn.Listen(1024 * 1024)
	grpcServer := grpc.NewServer()
	logger := slog.New(slog.NewJSONHandler(io.Discard, nil))
	notificationv1.RegisterNotificationServiceServer(grpcServer, notification.NewService(queue, logger))

	serveErr := make(chan error, 1)
	go func() { serveErr <- grpcServer.Serve(lis) }()
	t.Cleanup(func() {
		grpcServer.Stop()
		if err := <-serveErr; err != nil && !errors.Is(err, grpc.ErrServerStopped) {
			t.Errorf("Serve: %v", err)
		}
	})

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

	return notificationv1.NewNotificationServiceClient(conn)
}

func testContext(t *testing.T) context.Context {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	t.Cleanup(cancel)
	return ctx
}

var occurredAt = time.Date(2026, 1, 2, 3, 4, 5, 6000, time.UTC)

func validRequest(modify func(*notificationv1.SendNotificationRequest)) *notificationv1.SendNotificationRequest {
	req := &notificationv1.SendNotificationRequest{
		NotificationId: "APPLICATION_ACCEPTED",
		TargetId:       "1",
		Variables:      map[string]string{"appliedAt": "2026-01-02T12:04:05"},
		OccurredAt:     timestamppb.New(occurredAt),
	}
	if modify != nil {
		modify(req)
	}
	return req
}

func TestSendNotification(t *testing.T) {
	want := notification.Notification{
		NotificationID: "APPLICATION_ACCEPTED",
		TargetID:       "1",
		Variables:      map[string]string{"appliedAt": "2026-01-02T12:04:05"},
		OccurredAt:     occurredAt,
	}
	withoutVariables := want
	withoutVariables.Variables = nil

	tests := []struct {
		name        string
		req         *notificationv1.SendNotificationRequest
		queueErr    error
		wantCode    codes.Code
		wantMessage string
		wantQueued  []notification.Notification
	}{
		{
			name:       "受け付ける",
			req:        validRequest(nil),
			wantCode:   codes.OK,
			wantQueued: []notification.Notification{want},
		},
		{
			name:       "可変文言は省略できる",
			req:        validRequest(func(r *notificationv1.SendNotificationRequest) { r.Variables = nil }),
			wantCode:   codes.OK,
			wantQueued: []notification.Notification{withoutVariables},
		},
		{
			name:        "notification_id がない",
			req:         validRequest(func(r *notificationv1.SendNotificationRequest) { r.NotificationId = "" }),
			wantCode:    codes.InvalidArgument,
			wantMessage: "notification_id is required",
		},
		{
			name:        "target_id がない",
			req:         validRequest(func(r *notificationv1.SendNotificationRequest) { r.TargetId = "" }),
			wantCode:    codes.InvalidArgument,
			wantMessage: "target_id is required",
		},
		{
			name:        "occurred_at がない",
			req:         validRequest(func(r *notificationv1.SendNotificationRequest) { r.OccurredAt = nil }),
			wantCode:    codes.InvalidArgument,
			wantMessage: "occurred_at is required",
		},
		{
			name: "occurred_at が範囲外",
			req: validRequest(func(r *notificationv1.SendNotificationRequest) {
				r.OccurredAt = &timestamppb.Timestamp{Nanos: -1}
			}),
			wantCode:    codes.InvalidArgument,
			wantMessage: "occurred_at is invalid",
		},
		{
			name:        "空のリクエスト",
			req:         &notificationv1.SendNotificationRequest{},
			wantCode:    codes.InvalidArgument,
			wantMessage: "notification_id is required",
		},
		{
			name:        "キューが満杯",
			req:         validRequest(nil),
			queueErr:    notification.ErrQueueFull,
			wantCode:    codes.ResourceExhausted,
			wantMessage: "notification queue is full",
		},
		{
			name:        "停止中",
			req:         validRequest(nil),
			queueErr:    fmt.Errorf("enqueue: %w", notification.ErrQueueClosed),
			wantCode:    codes.Unavailable,
			wantMessage: "service is shutting down",
		},
		{
			name:        "追加に失敗した場合は内部の詳細を返さない",
			req:         validRequest(nil),
			queueErr:    errors.New("secret detail"),
			wantCode:    codes.Internal,
			wantMessage: "failed to accept notification",
		},
		{
			name:        "追加が期限切れ",
			req:         validRequest(nil),
			queueErr:    fmt.Errorf("enqueue: %w", context.DeadlineExceeded),
			wantCode:    codes.DeadlineExceeded,
			wantMessage: "enqueue: context deadline exceeded",
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			queue := &fakeQueue{err: tt.queueErr}
			client := newClient(t, queue)

			_, err := client.SendNotification(testContext(t), tt.req)

			st := status.Convert(err)
			if st.Code() != tt.wantCode || st.Message() != tt.wantMessage {
				t.Errorf("status = (%v, %q), want (%v, %q)", st.Code(), st.Message(), tt.wantCode, tt.wantMessage)
			}
			if !reflect.DeepEqual(queue.queued, tt.wantQueued) {
				t.Errorf("queued = %+v, want %+v", queue.queued, tt.wantQueued)
			}
		})
	}
}

func TestBatchSendNotifications(t *testing.T) {
	want := func(targetID string) notification.Notification {
		return notification.Notification{
			NotificationID: "APPLICATION_ACCEPTED",
			TargetID:       targetID,
			Variables:      map[string]string{"appliedAt": "2026-01-02T12:04:05"},
			OccurredAt:     occurredAt,
		}
	}
	withTarget := func(targetID string) *notificationv1.SendNotificationRequest {
		return validRequest(func(r *notificationv1.SendNotificationRequest) { r.TargetId = targetID })
	}
	batch := func(reqs ...*notificationv1.SendNotificationRequest) *notificationv1.BatchSendNotificationsRequest {
		return &notificationv1.BatchSendNotificationsRequest{Requests: reqs}
	}
	maxRequests := make([]*notificationv1.SendNotificationRequest, notification.MaxBatchSize)
	maxQueued := make([]notification.Notification, notification.MaxBatchSize)
	for i := range maxRequests {
		maxRequests[i] = withTarget(fmt.Sprint(i))
		maxQueued[i] = want(fmt.Sprint(i))
	}

	tests := []struct {
		name        string
		req         *notificationv1.BatchSendNotificationsRequest
		queueErr    error
		wantCode    codes.Code
		wantMessage string
		wantQueued  []notification.Notification
	}{
		{
			name:       "順番どおりに受け付ける",
			req:        batch(withTarget("1"), withTarget("2")),
			wantCode:   codes.OK,
			wantQueued: []notification.Notification{want("1"), want("2")},
		},
		{
			name:       "上限の件数まで受け付ける",
			req:        batch(maxRequests...),
			wantCode:   codes.OK,
			wantQueued: maxQueued,
		},
		{
			name:        "上限を超える",
			req:         batch(append(maxRequests, withTarget("over"))...),
			wantCode:    codes.InvalidArgument,
			wantMessage: fmt.Sprintf("requests must not exceed %d items: %d", notification.MaxBatchSize, notification.MaxBatchSize+1),
		},
		{
			name:        "空のリクエスト",
			req:         batch(),
			wantCode:    codes.InvalidArgument,
			wantMessage: "requests is required",
		},
		{
			name: "1件でも不正なら1件も受け付けない",
			req: batch(withTarget("1"), validRequest(func(r *notificationv1.SendNotificationRequest) {
				r.OccurredAt = nil
			})),
			wantCode:    codes.InvalidArgument,
			wantMessage: "requests[1]: occurred_at is required",
		},
		{
			name:        "キューが満杯",
			req:         batch(withTarget("1"), withTarget("2")),
			queueErr:    notification.ErrQueueFull,
			wantCode:    codes.ResourceExhausted,
			wantMessage: "notification queue is full",
		},
		{
			name:        "停止中",
			req:         batch(withTarget("1")),
			queueErr:    notification.ErrQueueClosed,
			wantCode:    codes.Unavailable,
			wantMessage: "service is shutting down",
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			queue := &fakeQueue{err: tt.queueErr}
			client := newClient(t, queue)

			_, err := client.BatchSendNotifications(testContext(t), tt.req)

			st := status.Convert(err)
			if st.Code() != tt.wantCode || st.Message() != tt.wantMessage {
				t.Errorf("status = (%v, %q), want (%v, %q)", st.Code(), st.Message(), tt.wantCode, tt.wantMessage)
			}
			if !reflect.DeepEqual(queue.queued, tt.wantQueued) {
				t.Errorf("queued = %+v, want %+v", queue.queued, tt.wantQueued)
			}
		})
	}
}

// キューの空きが足りない場合は、一部だけを受け付けない。
func TestBatchSendNotificationsIsAllOrNothing(t *testing.T) {
	queue := notification.NewMemoryQueue(2)
	client := newClient(t, queue)
	req := &notificationv1.BatchSendNotificationsRequest{
		Requests: []*notificationv1.SendNotificationRequest{validRequest(nil), validRequest(nil)},
	}
	if _, err := client.SendNotification(testContext(t), validRequest(nil)); err != nil {
		t.Fatalf("SendNotification: %v", err)
	}

	_, err := client.BatchSendNotifications(testContext(t), req)

	if code := status.Code(err); code != codes.ResourceExhausted {
		t.Fatalf("code = %v, want ResourceExhausted", code)
	}
	if rest, err := queue.Discard(); err != nil || len(rest) != 1 {
		t.Errorf("Discard = %d件, %v, want 1件", len(rest), err)
	}
}

// 送信がブロックしていても応答を返し、満杯になったら待たずに ResourceExhausted を返す。
// 送信は、応答後にキャンセルされるリクエストの ctx を使わない。
func TestSendNotificationDoesNotWaitForSend(t *testing.T) {
	started := make(chan context.Context, 10)
	release := make(chan struct{})
	sent := make(chan error, 10)
	sender := senderFunc(func(ctx context.Context, _ notification.Notification) error {
		started <- ctx
		<-release
		sent <- ctx.Err()
		return nil
	})
	queue := notification.NewMemoryQueue(1)
	cfg := testConfig
	cfg.Workers = 1
	d := notification.NewDispatcher(queue, sender, logging.New(&syncBuffer{}, ""), cfg)
	d.Start()
	client := newClient(t, queue)

	send := func() codes.Code {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel() // 応答を受けたらリクエストの ctx を終了する
		_, err := client.SendNotification(ctx, validRequest(nil))
		return status.Code(err)
	}
	if code := send(); code != codes.OK {
		t.Fatalf("1件目 = %v", code)
	}
	select {
	case <-started:
	case <-time.After(5 * time.Second):
		t.Fatal("送信が始まらない")
	}
	if code := send(); code != codes.OK { // キューで待つ
		t.Fatalf("2件目 = %v", code)
	}
	if code := send(); code != codes.ResourceExhausted {
		t.Fatalf("3件目 = %v, want ResourceExhausted", code)
	}

	close(release)
	if unsent := shutdown(t, d, 5*time.Second); unsent != 0 {
		t.Errorf("unsent = %d", unsent)
	}
	for range 2 {
		if err := <-sent; err != nil {
			t.Errorf("送信の ctx = %v", err)
		}
	}
	if code := send(); code != codes.Unavailable {
		t.Errorf("停止後 = %v, want Unavailable", code)
	}
}

func TestLogSender(t *testing.T) {
	var buf syncBuffer
	sender := notification.NewLogSender(logging.New(&buf, ""))

	err := sender.Send(context.Background(), notification.Notification{
		NotificationID: "APPLICATION_REJECTED",
		TargetID:       "42",
		Variables:      map[string]string{"appliedAt": "2026-01-02T12:04:05"},
		OccurredAt:     time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC),
	})
	if err != nil {
		t.Fatalf("Send: %v", err)
	}

	if lines := strings.Count(buf.String(), "\n"); lines != 1 {
		t.Fatalf("lines = %d, want 1: %s", lines, buf.String())
	}
	var got map[string]any
	if err := json.Unmarshal([]byte(buf.String()), &got); err != nil {
		t.Fatalf("Unmarshal: %v: %s", err, buf.String())
	}
	delete(got, "time")
	want := map[string]any{
		"severity":       "INFO",
		"message":        "通知送信",
		"notificationId": "APPLICATION_REJECTED",
		"targetId":       "42",
		"variables":      map[string]any{"appliedAt": "2026-01-02T12:04:05"},
		"occurredAt":     "2026-01-02T03:04:05Z",
	}
	if !reflect.DeepEqual(got, want) {
		t.Errorf("log = %v, want %v", got, want)
	}
}
