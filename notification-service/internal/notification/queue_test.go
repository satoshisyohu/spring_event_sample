package notification_test

import (
	"context"
	"errors"
	"reflect"
	"strconv"
	"sync"
	"testing"
	"time"

	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
)

func item(id int) notification.Notification {
	return notification.Notification{NotificationID: "ID-" + strconv.Itoa(id), TargetID: strconv.Itoa(id)}
}

func TestMemoryQueueEnqueue(t *testing.T) {
	tests := []struct {
		name     string
		capacity int
		queued   int
		closed   bool
		wantErr  error
	}{
		{name: "空きがある", capacity: 2, queued: 1},
		{name: "満杯", capacity: 2, queued: 2, wantErr: notification.ErrQueueFull},
		{name: "停止中", capacity: 2, closed: true, wantErr: notification.ErrQueueClosed},
		{name: "満杯で停止中は停止中を返す", capacity: 1, queued: 1, closed: true, wantErr: notification.ErrQueueClosed},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			q := notification.NewMemoryQueue(tt.capacity)
			for i := range tt.queued {
				if err := q.Enqueue(context.Background(), item(i)); err != nil {
					t.Fatalf("Enqueue: %v", err)
				}
			}
			if tt.closed {
				if err := q.Close(); err != nil {
					t.Fatalf("Close: %v", err)
				}
			}

			err := q.Enqueue(context.Background(), item(100))

			if !errors.Is(err, tt.wantErr) {
				t.Errorf("err = %v, want %v", err, tt.wantErr)
			}
		})
	}
}

func TestMemoryQueueDequeueAfterClose(t *testing.T) {
	q := notification.NewMemoryQueue(3)
	ctx := context.Background()
	for i := range 3 {
		if err := q.Enqueue(ctx, item(i)); err != nil {
			t.Fatalf("Enqueue: %v", err)
		}
	}
	for range 2 { // 複数回呼び出せる
		if err := q.Close(); err != nil {
			t.Fatalf("Close: %v", err)
		}
	}

	for i := range 3 {
		got, err := q.Dequeue(ctx)
		if err != nil || got.TargetID != item(i).TargetID {
			t.Fatalf("Dequeue = %+v, %v, want %+v", got, err, item(i))
		}
	}
	if _, err := q.Dequeue(ctx); !errors.Is(err, notification.ErrQueueClosed) {
		t.Errorf("err = %v, want ErrQueueClosed", err)
	}
}

func TestMemoryQueueDequeueContext(t *testing.T) {
	q := notification.NewMemoryQueue(1)

	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Millisecond)
	defer cancel()
	if _, err := q.Dequeue(ctx); !errors.Is(err, context.DeadlineExceeded) {
		t.Errorf("err = %v, want DeadlineExceeded", err)
	}

	// 終了した ctx では取り出さない
	if err := q.Enqueue(context.Background(), item(1)); err != nil {
		t.Fatalf("Enqueue: %v", err)
	}
	for range 100 {
		if _, err := q.Dequeue(ctx); !errors.Is(err, context.DeadlineExceeded) {
			t.Fatalf("err = %v, want DeadlineExceeded", err)
		}
	}
}

func TestMemoryQueueDiscard(t *testing.T) {
	q := notification.NewMemoryQueue(3)
	for i := range 2 {
		if err := q.Enqueue(context.Background(), item(i)); err != nil {
			t.Fatalf("Enqueue: %v", err)
		}
	}

	rest, err := q.Discard()

	if err != nil || !reflect.DeepEqual(rest, []notification.Notification{item(0), item(1)}) {
		t.Errorf("Discard = %+v, %v", rest, err)
	}
	if err := q.Enqueue(context.Background(), item(2)); !errors.Is(err, notification.ErrQueueClosed) {
		t.Errorf("err = %v, want ErrQueueClosed", err)
	}
	if rest, err := q.Discard(); err != nil || len(rest) != 0 {
		t.Errorf("2回目の Discard = %+v, %v", rest, err)
	}
}

func TestMemoryQueueCopiesVariables(t *testing.T) {
	q := notification.NewMemoryQueue(1)
	variables := map[string]string{"key": "before"}
	if err := q.Enqueue(context.Background(), notification.Notification{Variables: variables}); err != nil {
		t.Fatalf("Enqueue: %v", err)
	}

	variables["key"] = "after"
	variables["added"] = "value"

	got, err := q.Dequeue(context.Background())
	if err != nil {
		t.Fatalf("Dequeue: %v", err)
	}
	if want := map[string]string{"key": "before"}; !reflect.DeepEqual(got.Variables, want) {
		t.Errorf("variables = %v, want %v", got.Variables, want)
	}
}

// 追加と Close が競合しても panic せず、追加に成功した通知はすべて取り出せる。
func TestMemoryQueueConcurrentEnqueueAndClose(t *testing.T) {
	for range 200 {
		q := notification.NewMemoryQueue(1000)
		var (
			wg       sync.WaitGroup
			mu       sync.Mutex
			accepted int
		)
		start := make(chan struct{})
		for i := range 20 {
			wg.Go(func() {
				<-start
				err := q.Enqueue(context.Background(), item(i))
				switch {
				case err == nil:
					mu.Lock()
					accepted++
					mu.Unlock()
				case !errors.Is(err, notification.ErrQueueClosed):
					t.Errorf("Enqueue: %v", err)
				}
			})
		}
		wg.Go(func() {
			<-start
			if err := q.Close(); err != nil {
				t.Errorf("Close: %v", err)
			}
		})
		close(start)
		wg.Wait()

		rest, err := q.Discard()
		if err != nil || len(rest) != accepted {
			t.Fatalf("Discard = %d件, %v, want %d件", len(rest), err, accepted)
		}
	}
}

func TestMemoryQueueEnqueueAll(t *testing.T) {
	tests := []struct {
		name     string
		capacity int
		queued   int
		closed   bool
		wantErr  error
		wantRest []notification.Notification
	}{
		{name: "空きがちょうど足りる", capacity: 3, queued: 1,
			wantRest: []notification.Notification{item(0), item(100), item(101)}},
		{name: "空きが足りない場合は1件も追加しない", capacity: 3, queued: 2, wantErr: notification.ErrQueueFull,
			wantRest: []notification.Notification{item(0), item(1)}},
		{name: "停止中", capacity: 3, closed: true, wantErr: notification.ErrQueueClosed},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			q := notification.NewMemoryQueue(tt.capacity)
			for i := range tt.queued {
				if err := q.Enqueue(context.Background(), item(i)); err != nil {
					t.Fatalf("Enqueue: %v", err)
				}
			}
			if tt.closed {
				if err := q.Close(); err != nil {
					t.Fatalf("Close: %v", err)
				}
			}

			err := q.EnqueueAll(context.Background(), []notification.Notification{item(100), item(101)})

			if !errors.Is(err, tt.wantErr) {
				t.Errorf("err = %v, want %v", err, tt.wantErr)
			}
			rest, err := q.Discard()
			if err != nil || !reflect.DeepEqual(rest, tt.wantRest) {
				t.Errorf("Discard = %+v, %v, want %+v", rest, err, tt.wantRest)
			}
		})
	}
}

func TestMemoryQueueEnqueueAllCopiesVariables(t *testing.T) {
	q := notification.NewMemoryQueue(2)
	variables := map[string]string{"key": "before"}
	ns := []notification.Notification{{Variables: variables}, {Variables: variables}}
	if err := q.EnqueueAll(context.Background(), ns); err != nil {
		t.Fatalf("EnqueueAll: %v", err)
	}

	variables["key"] = "after"
	ns[0].TargetID = "changed"

	rest, err := q.Discard()
	if err != nil || len(rest) != 2 {
		t.Fatalf("Discard = %+v, %v", rest, err)
	}
	for _, got := range rest {
		if got.TargetID != "" || !reflect.DeepEqual(got.Variables, map[string]string{"key": "before"}) {
			t.Errorf("got = %+v, want 追加した時点の内容", got)
		}
	}
}
