package notification

import (
	"context"
	"log/slog"
	"time"
)

// Notification は送付する通知の内容。
type Notification struct {
	// 通知ID。本文は送付する側がこのIDから決定する
	NotificationID string
	// 通知対象のID
	TargetID string
	// 通知ごとの可変文言
	Variables map[string]string
	// 発生日時
	OccurredAt time.Time
}

// Sender は通知を送付する。実際の送付先を追加する場合は、このインターフェースを実装する。
// 複数のワーカーから並行して呼び出される。
// ctx にはタイムアウトと停止時の打ち切りが反映されるため、ctx が終了したら速やかに戻る。
type Sender interface {
	Send(ctx context.Context, n Notification) error
}

// LogSender は仮実装で、通知内容をログに出力する。
type LogSender struct {
	logger *slog.Logger
}

// NewLogSender は logger に出力する LogSender を返す。
func NewLogSender(logger *slog.Logger) *LogSender {
	return &LogSender{logger: logger}
}

// Send は通知内容をログに出力する。
func (s *LogSender) Send(ctx context.Context, n Notification) error {
	s.logger.LogAttrs(ctx, slog.LevelInfo, "通知送信",
		slog.String("notificationId", n.NotificationID),
		slog.String("targetId", n.TargetID),
		slog.Any("variables", n.Variables),
		slog.Time("occurredAt", n.OccurredAt),
	)
	return nil
}
