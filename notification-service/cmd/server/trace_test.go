package main

import (
	"bytes"
	"context"
	"encoding/json"
	"net"
	"regexp"
	"strings"
	"sync"
	"testing"
	"time"

	"google.golang.org/grpc"
	"google.golang.org/grpc/credentials/insecure"
	"google.golang.org/grpc/metadata"
	"google.golang.org/protobuf/types/known/timestamppb"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/logging"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/server"
)

type lockedBuffer struct {
	mu  sync.Mutex
	buf bytes.Buffer
}

func (b *lockedBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.Write(p)
}

func (b *lockedBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.String()
}

// 受け付けのログと、別の goroutine で送信するログが、同じトレース ID になることを確認する
func TestTraceIDFollowsNotificationThroughQueue(t *testing.T) {
	const traceID = "4bf92f3577b34da6a3ce929d0e0e4736"

	tests := []struct {
		name        string
		traceparent string
		// 空の場合は、サービスが新しいトレース ID を発行する
		wantTraceID string
	}{
		{name: "呼び出し元のトレース ID を引き継ぐ", traceparent: "00-" + traceID + "-00f067aa0ba902b7-01", wantTraceID: traceID},
		{name: "サンプリングしないトレースも引き継ぐ", traceparent: "00-" + traceID + "-00f067aa0ba902b7-00", wantTraceID: traceID},
		{name: "traceparent がない"},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			buf := &lockedBuffer{}
			logger := logging.New(buf, "")
			queue := notification.NewMemoryQueue(1)
			dispatcher := notification.NewDispatcher(queue, notification.NewLogSender(logger), logger,
				notification.DispatcherConfig{Workers: 1, SendTimeout: time.Second, AbortGrace: time.Second})
			srv := server.New(notification.NewService(queue, logger), logger, server.Options{})

			lis, err := net.Listen("tcp", "127.0.0.1:0")
			if err != nil {
				t.Fatalf("Listen: %v", err)
			}
			ctx, stop := context.WithCancel(context.Background())
			done := make(chan error, 1)
			go func() {
				done <- serve(ctx, lis, srv, dispatcher, shutdownBudget{grpcStop: time.Second, drain: 2 * time.Second})
			}()

			conn, err := grpc.NewClient(lis.Addr().String(), grpc.WithTransportCredentials(insecure.NewCredentials()))
			if err != nil {
				t.Fatalf("NewClient: %v", err)
			}
			defer conn.Close()

			callCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			defer cancel()
			if tt.traceparent != "" {
				callCtx = metadata.AppendToOutgoingContext(callCtx, "traceparent", tt.traceparent)
			}
			_, err = notificationv1.NewNotificationServiceClient(conn).SendNotification(callCtx,
				&notificationv1.SendNotificationRequest{
					NotificationId: "APPLICATION_ACCEPTED", TargetId: "1", OccurredAt: timestamppb.Now(),
				})
			if err != nil {
				t.Fatalf("SendNotification: %v", err)
			}
			// 停止するとキューの残りを送信するため、停止の完了後にログを確認する
			stop()
			if err := <-done; err != nil {
				t.Fatalf("serve: %v", err)
			}

			traceIDs := map[string]string{}
			for line := range strings.Lines(buf.String()) {
				var entry map[string]any
				if err := json.Unmarshal([]byte(line), &entry); err != nil {
					t.Fatalf("Unmarshal: %v: %s", err, line)
				}
				message, _ := entry["message"].(string)
				if id, ok := entry["traceId"].(string); ok {
					traceIDs[message] = id
				}
			}
			accepted, sent := traceIDs["通知を受け付けました"], traceIDs["通知送信"]
			if !regexp.MustCompile(`^[0-9a-f]{32}$`).MatchString(accepted) {
				t.Fatalf("accepted traceId = %q: %s", accepted, buf.String())
			}
			if sent != accepted {
				t.Errorf("sent traceId = %q, accepted traceId = %q", sent, accepted)
			}
			if tt.wantTraceID != "" && accepted != tt.wantTraceID {
				t.Errorf("traceId = %q, want %q", accepted, tt.wantTraceID)
			}
		})
	}
}
