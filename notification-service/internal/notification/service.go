// Package notification は通知を受け付ける gRPC サービスを提供する。
package notification

import (
	"context"
	"errors"
	"log/slog"

	"go.opentelemetry.io/otel/trace"
	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"

	notificationv1 "github.com/satoshisyohu/spring_event_sample/notification-service/gen/notification/v1"
)

// Service は notification.v1.NotificationService の実装。
type Service struct {
	notificationv1.UnimplementedNotificationServiceServer

	queue  Queue
	logger *slog.Logger
}

// NewService は受け付けた通知を queue に追加する Service を返す。
func NewService(queue Queue, logger *slog.Logger) *Service {
	return &Service{queue: queue, logger: logger}
}

// SendNotification はリクエストを検証して通知を受け付け、送信の完了を待たずに応答する。
func (s *Service) SendNotification(
	ctx context.Context, req *notificationv1.SendNotificationRequest,
) (*notificationv1.SendNotificationResponse, error) {
	if err := validate(req); err != nil {
		s.logger.WarnContext(ctx, "不正なリクエストです", slog.String("error", err.Error()))
		return nil, status.Error(codes.InvalidArgument, err.Error())
	}

	n := Notification{
		NotificationID: req.GetNotificationId(),
		TargetID:       req.GetTargetId(),
		Variables:      req.GetVariables(),
		OccurredAt:     req.GetOccurredAt().AsTime(),
		SpanContext:    trace.SpanContextFromContext(ctx),
	}
	if err := s.queue.Enqueue(ctx, n); err != nil {
		return nil, s.rejected(ctx, n, err)
	}
	s.logger.InfoContext(ctx, "通知を受け付けました",
		slog.String("notificationId", n.NotificationID),
		slog.String("targetId", n.TargetID),
	)

	return &notificationv1.SendNotificationResponse{}, nil
}

// rejected は受け付けられなかった理由をログに残し、呼び出し元に返すエラーにする。
func (s *Service) rejected(ctx context.Context, n Notification, err error) error {
	level, st := slog.LevelWarn, (*status.Status)(nil)
	switch {
	case errors.Is(err, ErrQueueFull):
		st = status.New(codes.ResourceExhausted, ErrQueueFull.Error())
	case errors.Is(err, ErrQueueClosed):
		st = status.New(codes.Unavailable, "service is shutting down")
	case errors.Is(err, context.Canceled), errors.Is(err, context.DeadlineExceeded):
		st = status.FromContextError(err)
	default:
		// 内部の詳細は呼び出し元に返さない
		level, st = slog.LevelError, status.New(codes.Internal, "failed to accept notification")
	}
	s.logger.LogAttrs(ctx, level, "通知を受け付けられませんでした",
		slog.String("notificationId", n.NotificationID),
		slog.String("targetId", n.TargetID),
		slog.String("error", err.Error()),
	)
	return st.Err()
}

// validate は必須項目を検証する。
func validate(req *notificationv1.SendNotificationRequest) error {
	if req.GetNotificationId() == "" {
		return errors.New("notification_id is required")
	}
	if req.GetTargetId() == "" {
		return errors.New("target_id is required")
	}
	if req.GetOccurredAt() == nil {
		return errors.New("occurred_at is required")
	}
	// Timestamp の範囲外の値は受け付けない
	if err := req.GetOccurredAt().CheckValid(); err != nil {
		return errors.New("occurred_at is invalid")
	}
	return nil
}
