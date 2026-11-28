package notification

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"runtime/debug"
	"sync"
	"time"
)

// 取り出しに失敗した場合に、次の取り出しまで待つ時間
const dequeueRetryInterval = time.Second

// 停止までに送りきれなかった通知の状態
const (
	// 送信を始めていない
	stateQueued = "queued"
	// 送信を始めたが、完了を確認できていない。送信できている可能性がある
	stateSending = "sending"
)

// DispatcherConfig は Dispatcher の設定。
type DispatcherConfig struct {
	// 並行して送信するワーカーの数
	Workers int
	// 1件の送信のタイムアウト
	SendTimeout time.Duration
	// 停止で送信を打ち切った後に、ワーカーの終了を待つ時間
	AbortGrace time.Duration
}

type unsentNotification struct {
	notification Notification
	state        string
}

// Dispatcher はキューから通知を取り出して、非同期に送信する。
// 送信に失敗した場合はログを残すだけで、再送はしない。
type Dispatcher struct {
	queue  Queue
	sender Sender
	logger *slog.Logger
	cfg    DispatcherConfig

	// 送信はリクエストと切り離す。停止の時間切れの場合に終了する
	ctx   context.Context
	abort context.CancelFunc
	wg    sync.WaitGroup

	mu sync.Mutex
	// ワーカーごとの送信中の通知
	sending map[int]Notification
	// 停止で打ち切ったため、送りきれなかった通知
	unsent []unsentNotification
}

// NewDispatcher は queue の通知を sender で送信する Dispatcher を返す。
func NewDispatcher(queue Queue, sender Sender, logger *slog.Logger, cfg DispatcherConfig) *Dispatcher {
	ctx, abort := context.WithCancel(context.Background())
	return &Dispatcher{
		queue:   queue,
		sender:  sender,
		logger:  logger,
		cfg:     cfg,
		ctx:     ctx,
		abort:   abort,
		sending: make(map[int]Notification),
	}
}

// Start はワーカーを起動する。1回だけ呼び出す。
func (d *Dispatcher) Start() {
	for id := range d.cfg.Workers {
		d.wg.Go(func() { d.work(id) })
	}
}

// Shutdown は受け付けを止めて、残りの通知を送信する。
// ctx が終了するまでに送りきれなかった通知はログに残し、その件数を返す。1回だけ呼び出す。
func (d *Dispatcher) Shutdown(ctx context.Context) int {
	if err := d.queue.Close(); err != nil {
		d.logger.Error("キューを閉じられませんでした", slog.String("error", err.Error()))
	}

	done := make(chan struct{})
	go func() {
		d.wg.Wait()
		close(done)
	}()

	select {
	case <-done:
	case <-ctx.Done():
		d.abort()
		// 打ち切りに応じない送信は待たない
		select {
		case <-done:
		case <-time.After(d.cfg.AbortGrace):
		}
	}
	d.abort()

	return d.reportUnsent()
}

func (d *Dispatcher) work(id int) {
	for d.ctx.Err() == nil {
		n, err := d.queue.Dequeue(d.ctx)
		switch {
		case errors.Is(err, ErrQueueClosed):
			return
		case err != nil:
			if d.ctx.Err() != nil {
				return
			}
			d.logger.Error("キューからの取り出しに失敗しました", slog.String("error", err.Error()))
			select {
			case <-d.ctx.Done():
			case <-time.After(dequeueRetryInterval):
			}
		default:
			d.deliver(id, n)
		}
	}
}

func (d *Dispatcher) deliver(id int, n Notification) {
	if !d.begin(id, n) {
		return
	}
	d.finish(id, n, d.send(n))
}

// begin は送信中として記録する。停止で打ち切った後は送信せず、false を返す。
func (d *Dispatcher) begin(id int, n Notification) bool {
	d.mu.Lock()
	defer d.mu.Unlock()

	if d.ctx.Err() != nil {
		d.unsent = append(d.unsent, unsentNotification{notification: n, state: stateQueued})
		return false
	}
	d.sending[id] = n
	return true
}

func (d *Dispatcher) finish(id int, n Notification, err error) {
	d.mu.Lock()
	delete(d.sending, id)
	aborted := err != nil && d.ctx.Err() != nil
	if aborted {
		d.unsent = append(d.unsent, unsentNotification{notification: n, state: stateSending})
	}
	d.mu.Unlock()

	if err != nil && !aborted {
		d.logger.ErrorContext(n.traceContext(context.Background()), "通知の送信に失敗しました",
			slog.String("notificationId", n.NotificationID),
			slog.String("targetId", n.TargetID),
			slog.String("error", err.Error()),
		)
	}
}

// send は1件を送信する。panic してもワーカーを止めないように、エラーに変換する。
func (d *Dispatcher) send(n Notification) (err error) {
	ctx, cancel := context.WithTimeout(n.traceContext(d.ctx), d.cfg.SendTimeout)
	defer cancel()

	defer func() {
		if r := recover(); r != nil {
			d.logger.ErrorContext(ctx, "通知の送信で panic が発生しました",
				slog.Any("panic", r),
				slog.String("stack", string(debug.Stack())),
			)
			err = fmt.Errorf("panic: %v", r)
		}
	}()

	return d.sender.Send(ctx, n)
}

func (d *Dispatcher) reportUnsent() int {
	d.mu.Lock()
	unsent := append([]unsentNotification(nil), d.unsent...)
	for _, n := range d.sending {
		unsent = append(unsent, unsentNotification{notification: n, state: stateSending})
	}
	d.mu.Unlock()

	rest, err := d.queue.Discard()
	if err != nil {
		d.logger.Error("キューに残った通知を取り出せませんでした", slog.String("error", err.Error()))
	}
	for _, n := range rest {
		unsent = append(unsent, unsentNotification{notification: n, state: stateQueued})
	}

	if len(unsent) == 0 {
		d.logger.Info("通知の送信を停止しました", slog.Int("unsentCount", 0))
		return 0
	}
	// 強制終了に備えて、件数を先に出力する
	d.logger.Error("停止までに送りきれなかった通知があります", slog.Int("unsentCount", len(unsent)))
	for _, u := range unsent {
		d.logger.ErrorContext(u.notification.traceContext(context.Background()), "通知を送りきれませんでした",
			slog.String("notificationId", u.notification.NotificationID),
			slog.String("targetId", u.notification.TargetID),
			slog.String("state", u.state),
		)
	}
	return len(unsent)
}
