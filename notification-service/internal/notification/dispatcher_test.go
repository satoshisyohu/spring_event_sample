package notification_test

import (
	"context"
	"errors"
	"math/rand/v2"
	"slices"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/logging"
	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
)

var testConfig = notification.DispatcherConfig{
	Workers:     2,
	SendTimeout: 5 * time.Second,
	AbortGrace:  200 * time.Millisecond,
}

func enqueue(t *testing.T, q notification.Queue, count int) {
	t.Helper()
	for i := range count {
		if err := q.Enqueue(context.Background(), item(i)); err != nil {
			t.Fatalf("Enqueue: %v", err)
		}
	}
}

// shutdown は timeout を期限にして停止し、送りきれなかった件数を返す。停止が返らない場合は失敗にする。
func shutdown(t *testing.T, d *notification.Dispatcher, timeout time.Duration) int {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()

	result := make(chan int, 1)
	go func() { result <- d.Shutdown(ctx) }()
	select {
	case n := <-result:
		return n
	case <-time.After(timeout + 5*time.Second):
		t.Fatal("Shutdown が返らない")
		return 0
	}
}

func TestDispatcherContinuesAfterFailure(t *testing.T) {
	tests := []struct {
		name string
		// fail は1件目の送信で実行する
		fail        func(context.Context) error
		sendTimeout time.Duration
		wantError   string
		wantPanic   bool
	}{
		{
			name:        "エラー",
			fail:        func(context.Context) error { return errors.New("boom") },
			sendTimeout: time.Second,
			wantError:   "boom",
		},
		{
			name:        "panic",
			fail:        func(context.Context) error { panic("crash") },
			sendTimeout: time.Second,
			wantError:   "panic: crash",
			wantPanic:   true,
		},
		{
			name: "1件ごとのタイムアウト",
			fail: func(ctx context.Context) error {
				<-ctx.Done()
				return ctx.Err()
			},
			sendTimeout: 30 * time.Millisecond,
			wantError:   context.DeadlineExceeded.Error(),
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			var buf syncBuffer
			var (
				mu    sync.Mutex
				calls []string
			)
			sender := senderFunc(func(ctx context.Context, n notification.Notification) error {
				mu.Lock()
				calls = append(calls, n.TargetID)
				first := len(calls) == 1
				mu.Unlock()
				if first {
					return tt.fail(ctx)
				}
				return nil
			})
			q := notification.NewMemoryQueue(10)
			enqueue(t, q, 3)
			cfg := notification.DispatcherConfig{Workers: 1, SendTimeout: tt.sendTimeout, AbortGrace: time.Second}
			d := notification.NewDispatcher(q, sender, logging.New(&buf, ""), cfg)

			d.Start()
			unsent := shutdown(t, d, 5*time.Second)

			// 失敗した通知は再送せず、次の通知を送る
			if want := []string{"0", "1", "2"}; !slices.Equal(calls, want) {
				t.Errorf("calls = %v, want %v", calls, want)
			}
			if unsent != 0 {
				t.Errorf("unsent = %d, want 0", unsent)
			}
			failures := logEntries(t, &buf, "通知の送信に失敗しました")
			if len(failures) != 1 {
				t.Fatalf("failures = %v", failures)
			}
			for key, want := range map[string]string{
				"severity": "ERROR", "notificationId": "ID-0", "targetId": "0", "error": tt.wantError,
			} {
				if failures[0][key] != want {
					t.Errorf("%s = %v, want %s", key, failures[0][key], want)
				}
			}
			panics := logEntries(t, &buf, "通知の送信で panic が発生しました")
			if got := len(panics) == 1; got != tt.wantPanic {
				t.Errorf("panic のログ = %v, want %v", panics, tt.wantPanic)
			}
		})
	}
}

func TestDispatcherSendContextHasDeadline(t *testing.T) {
	remaining := make(chan time.Duration, 1)
	sender := senderFunc(func(ctx context.Context, _ notification.Notification) error {
		deadline, ok := ctx.Deadline()
		if !ok {
			remaining <- 0
			return nil
		}
		remaining <- time.Until(deadline)
		return nil
	})
	q := notification.NewMemoryQueue(1)
	enqueue(t, q, 1)
	d := notification.NewDispatcher(q, sender, logging.New(&syncBuffer{}, ""), testConfig)

	d.Start()
	shutdown(t, d, 5*time.Second)

	if got := <-remaining; got <= 0 || got > testConfig.SendTimeout {
		t.Errorf("期限までの時間 = %v", got)
	}
}

func TestDispatcherShutdown(t *testing.T) {
	// honorCtx は打ち切りに応じる送信、ignoreCtx は応じない送信
	block := make(chan struct{})
	t.Cleanup(func() { close(block) })
	honorCtx := func(ctx context.Context, _ notification.Notification) error {
		<-ctx.Done()
		return ctx.Err()
	}
	ignoreCtx := func(context.Context, notification.Notification) error {
		<-block
		return nil
	}
	slow := func(context.Context, notification.Notification) error {
		time.Sleep(10 * time.Millisecond)
		return nil
	}

	tests := []struct {
		name        string
		sender      senderFunc
		workers     int
		items       int
		timeout     time.Duration
		wantUnsent  int
		wantSending int
	}{
		{name: "残りをすべて送る", sender: slow, workers: 2, items: 20, timeout: 5 * time.Second},
		{name: "通知がない", sender: slow, workers: 2, timeout: 5 * time.Second},
		{
			name: "時間切れ", sender: honorCtx, workers: 2, items: 5, timeout: 100 * time.Millisecond,
			wantUnsent: 5, wantSending: 2,
		},
		{
			name: "打ち切りに応じない送信があっても戻る", sender: ignoreCtx, workers: 2, items: 5,
			timeout: 100 * time.Millisecond, wantUnsent: 5, wantSending: 2,
		},
		{
			name: "ワーカーがない場合も残りを記録する", sender: slow, workers: 0, items: 3,
			timeout: 100 * time.Millisecond, wantUnsent: 3,
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			var buf syncBuffer
			q := notification.NewMemoryQueue(100)
			cfg := testConfig
			cfg.Workers = tt.workers
			d := notification.NewDispatcher(q, tt.sender, logging.New(&buf, ""), cfg)
			d.Start()
			enqueue(t, q, tt.items)
			// ワーカーが送信を始めるのを待つ
			time.Sleep(20 * time.Millisecond)

			unsent := shutdown(t, d, tt.timeout)

			if unsent != tt.wantUnsent {
				t.Errorf("unsent = %d, want %d", unsent, tt.wantUnsent)
			}
			if err := q.Enqueue(context.Background(), item(0)); !errors.Is(err, notification.ErrQueueClosed) {
				t.Errorf("停止後の Enqueue = %v, want ErrQueueClosed", err)
			}

			message := "通知の送信を停止しました"
			if tt.wantUnsent > 0 {
				message = "停止までに送りきれなかった通知があります"
			}
			summary := logEntries(t, &buf, message)
			if len(summary) != 1 || summary[0]["unsentCount"] != float64(tt.wantUnsent) {
				t.Errorf("件数のログ = %v", summary)
			}

			var targets []string
			sending := 0
			for _, entry := range logEntries(t, &buf, "通知を送りきれませんでした") {
				target, _ := entry["targetId"].(string)
				targets = append(targets, target)
				if entry["notificationId"] != "ID-"+target || entry["severity"] != "ERROR" {
					t.Errorf("entry = %v", entry)
				}
				if entry["state"] == "sending" {
					sending++
				}
			}
			slices.Sort(targets)
			if len(targets) != tt.wantUnsent || len(slices.Compact(targets)) != tt.wantUnsent {
				t.Errorf("targets = %v, want %d件", targets, tt.wantUnsent)
			}
			if sending != tt.wantSending {
				t.Errorf("sending = %d, want %d", sending, tt.wantSending)
			}
			// 打ち切りは送信の失敗として扱わない
			if failures := logEntries(t, &buf, "通知の送信に失敗しました"); len(failures) != 0 {
				t.Errorf("failures = %v", failures)
			}
		})
	}
}

// 受け付けと停止が並行しても、受け付けた通知は「送信した」か「送りきれなかったと記録した」のどちらか一方になる。
func TestDispatcherNeverDropsAcceptedNotificationSilently(t *testing.T) {
	for range 100 {
		var buf syncBuffer
		var (
			mu       sync.Mutex
			accepted []string
			sent     []string
		)
		sender := senderFunc(func(ctx context.Context, n notification.Notification) error {
			select {
			case <-ctx.Done():
				return ctx.Err()
			case <-time.After(time.Duration(rand.IntN(200)) * time.Microsecond):
			}
			mu.Lock()
			defer mu.Unlock()
			sent = append(sent, n.TargetID)
			return nil
		})
		q := notification.NewMemoryQueue(50)
		cfg := notification.DispatcherConfig{Workers: 3, SendTimeout: time.Second, AbortGrace: time.Second}
		d := notification.NewDispatcher(q, sender, logging.New(&buf, ""), cfg)
		d.Start()

		var producers sync.WaitGroup
		for i := range 60 {
			producers.Go(func() {
				time.Sleep(time.Duration(rand.IntN(2000)) * time.Microsecond)
				err := q.Enqueue(context.Background(), item(i))
				switch {
				case err == nil:
					mu.Lock()
					defer mu.Unlock()
					accepted = append(accepted, item(i).TargetID)
				case !errors.Is(err, notification.ErrQueueClosed) && !errors.Is(err, notification.ErrQueueFull):
					t.Errorf("Enqueue: %v", err)
				}
			})
		}
		time.Sleep(time.Duration(rand.IntN(2000)) * time.Microsecond)
		unsent := shutdown(t, d, time.Duration(rand.IntN(2000))*time.Microsecond)
		producers.Wait()

		got := slices.Clone(sent)
		logged := logEntries(t, &buf, "通知を送りきれませんでした")
		for _, entry := range logged {
			got = append(got, entry["targetId"].(string))
		}
		slices.Sort(got)
		slices.Sort(accepted)
		if unsent != len(logged) || !slices.Equal(got, accepted) {
			t.Fatalf("accepted = %v\n送信と未送信の合計 = %v (unsent = %d)\n%s",
				accepted, got, unsent, strings.TrimSpace(buf.String()))
		}
	}
}

// flakyQueue は取り出しに1回失敗し、停止時の処理にも失敗するキュー。
type flakyQueue struct {
	*notification.MemoryQueue
	once sync.Once
}

func (q *flakyQueue) Dequeue(ctx context.Context) (notification.Notification, error) {
	var err error
	q.once.Do(func() { err = errors.New("connection refused") })
	if err != nil {
		return notification.Notification{}, err
	}
	return q.MemoryQueue.Dequeue(ctx)
}

func (q *flakyQueue) Close() error {
	return errors.Join(q.MemoryQueue.Close(), errors.New("close failed"))
}

func (q *flakyQueue) Discard() ([]notification.Notification, error) {
	return nil, errors.New("discard failed")
}

func TestDispatcherQueueErrors(t *testing.T) {
	var buf syncBuffer
	sent := make(chan string, 1)
	sender := senderFunc(func(_ context.Context, n notification.Notification) error {
		sent <- n.TargetID
		return nil
	})
	q := &flakyQueue{MemoryQueue: notification.NewMemoryQueue(1)}
	enqueue(t, q, 1)
	cfg := testConfig
	cfg.Workers = 1
	d := notification.NewDispatcher(q, sender, logging.New(&buf, ""), cfg)

	d.Start()
	select {
	case <-sent:
	case <-time.After(5 * time.Second):
		t.Fatal("取り出しに失敗した後に送信しない")
	}
	shutdown(t, d, 5*time.Second)

	for _, message := range []string{
		"キューからの取り出しに失敗しました",
		"キューを閉じられませんでした",
		"キューに残った通知を取り出せませんでした",
	} {
		if entries := logEntries(t, &buf, message); len(entries) != 1 {
			t.Errorf("%s = %v", message, entries)
		}
	}
}
