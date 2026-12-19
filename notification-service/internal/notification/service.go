// Package notification は通知を受け付ける gRPC サービスを提供する。
package notification

import (
	"context"
	"errors"
	"fmt"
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

// MaxBatchSize は BatchSendNotifications で1回に受け付ける通知の上限。
const MaxBatchSize = 100

// SendNotification はリクエストを検証して通知を受け付け、送信の完了を待たずに応答する。
func (s *Service) SendNotification(
	ctx context.Context, req *notificationv1.SendNotificationRequest,
) (*notificationv1.SendNotificationResponse, error) {
	if err := validate(req); err != nil {
		s.logger.WarnContext(ctx, "不正なリクエストです", slog.String("error", err.Error()))
		return nil, status.Error(codes.InvalidArgument, err.Error())
	}

	n := toNotification(ctx, req)
	if err := s.queue.Enqueue(ctx, n); err != nil {
		return nil, s.rejected(ctx, []Notification{n}, err)
	}
	s.accepted(ctx, []Notification{n})

	return &notificationv1.SendNotificationResponse{}, nil
}

// BatchSendNotifications は複数の通知をまとめて検証して受け付ける。
// すべての通知を受け付けるか、1件も受け付けないかのどちらかになる。
func (s *Service) BatchSendNotifications(
	ctx context.Context, req *notificationv1.BatchSendNotificationsRequest,
) (*notificationv1.BatchSendNotificationsResponse, error) {
	if err := validateBatch(req); err != nil {
		s.logger.WarnContext(ctx, "不正なリクエストです", slog.String("error", err.Error()))
		return nil, status.Error(codes.InvalidArgument, err.Error())
	}

	ns := make([]Notification, len(req.GetRequests()))
	for i, r := range req.GetRequests() {
		ns[i] = toNotification(ctx, r)
	}
	if err := s.queue.EnqueueAll(ctx, ns); err != nil {
		return nil, s.rejected(ctx, ns, err)
	}
	s.accepted(ctx, ns)

	return &notificationv1.BatchSendNotificationsResponse{}, nil
}

func toNotification(ctx context.Context, req *notificationv1.SendNotificationRequest) Notification {
	return Notification{
		NotificationID: req.GetNotificationId(),
		TargetID:       req.GetTargetId(),
		Variables:      req.GetVariables(),
		OccurredAt:     req.GetOccurredAt().AsTime(),
		SpanContext:    trace.SpanContextFromContext(ctx),
	}
}

// accepted は受け付けた通知を1件ずつログに残す。
func (s *Service) accepted(ctx context.Context, ns []Notification) {
	for _, n := range ns {
		s.logger.InfoContext(ctx, "通知を受け付けました",
			slog.String("notificationId", n.NotificationID),
			slog.String("targetId", n.TargetID),
		)
	}
}

// rejected は受け付けられなかった理由を通知ごとにログに残し、呼び出し元に返すエラーにする。
func (s *Service) rejected(ctx context.Context, ns []Notification, err error) error {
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
	for _, n := range ns {
		s.logger.LogAttrs(ctx, level, "通知を受け付けられませんでした",
			slog.String("notificationId", n.NotificationID),
			slog.String("targetId", n.TargetID),
			slog.String("error", err.Error()),
		)
	}
	return st.Err()
}

// validateBatch は件数と、各通知の必須項目を検証する。
func validateBatch(req *notificationv1.BatchSendNotificationsRequest) error {
	switch n := len(req.GetRequests()); {
	case n == 0:
		return errors.New("requests is required")
	case n > MaxBatchSize:
		return fmt.Errorf("requests must not exceed %d items: %d", MaxBatchSize, n)
	}
	for i, r := range req.GetRequests() {
		if err := validate(r); err != nil {
			return fmt.Errorf("requests[%d]: %w", i, err)
		}
	}
	return nil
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
