package notification

import (
	"context"
	"errors"
	"maps"
	"sync"
)

var (
	// ErrQueueFull はキューが満杯で受け付けられないことを表す。
	ErrQueueFull = errors.New("notification queue is full")
	// ErrQueueClosed はキューが受け付けを止めたことを表す。
	ErrQueueClosed = errors.New("notification queue is closed")
)

// Queue は受け付けた通知を、送信するまで保持する。
// 永続化する場合は、このインターフェースを実装して差し替える。
// すべてのメソッドは、並行して呼び出せる必要がある。
type Queue interface {
	// Enqueue は通知を追加する。空きを待たず、満杯の場合は ErrQueueFull、
	// Close の後は ErrQueueClosed を返す。
	// 呼び出し元が戻った後に n の内容を変更しても、追加した通知は変わらない。
	Enqueue(ctx context.Context, n Notification) error
	// EnqueueAll は ns をすべて追加するか、1件も追加しないかのどちらかになる。
	// 空きが len(ns) 件に満たない場合は ErrQueueFull を返す。その他は Enqueue と同じ。
	EnqueueAll(ctx context.Context, ns []Notification) error
	// Dequeue は通知を1件取り出す。ない場合は、追加されるか ctx が終了するまで待つ。
	// Close の後は残りを返し、なくなったら ErrQueueClosed を返す。
	Dequeue(ctx context.Context) (Notification, error)
	// Close は受け付けを止める。
	Close() error
	// Discard は停止の時間切れで送れなくなる通知を取り出して返す。Close の後に呼び出す。
	// 次の起動で送れる実装 (永続化する実装) は、何も返さなくてよい。
	Discard() ([]Notification, error)
}

// MemoryQueue はメモリ上の上限つきのキュー。プロセスが終了すると内容は失われる。
type MemoryQueue struct {
	// Close した後の channel に送信しないように、送信と close を排他する
	mu     sync.Mutex
	closed bool
	items  chan Notification
}

var _ Queue = (*MemoryQueue)(nil)

// NewMemoryQueue は capacity 件まで保持する MemoryQueue を返す。capacity は 1 以上にする。
func NewMemoryQueue(capacity int) *MemoryQueue {
	return &MemoryQueue{items: make(chan Notification, capacity)}
}

// Enqueue は通知を追加する。
func (q *MemoryQueue) Enqueue(_ context.Context, n Notification) error {
	// 値はすべて string のため、浅いコピーで呼び出し元の変更の影響を受けなくなる
	n.Variables = maps.Clone(n.Variables)

	q.mu.Lock()
	defer q.mu.Unlock()

	if q.closed {
		return ErrQueueClosed
	}
	select {
	case q.items <- n:
		return nil
	default:
		return ErrQueueFull
	}
}

// EnqueueAll は ns をすべて追加する。空きが足りない場合は1件も追加しない。
func (q *MemoryQueue) EnqueueAll(_ context.Context, ns []Notification) error {
	items := make([]Notification, len(ns))
	for i, n := range ns {
		n.Variables = maps.Clone(n.Variables)
		items[i] = n
	}

	q.mu.Lock()
	defer q.mu.Unlock()

	if q.closed {
		return ErrQueueClosed
	}
	// 追加は mu の中だけで行うため、確認してから追加するまでに空きは減らない
	if cap(q.items)-len(q.items) < len(items) {
		return ErrQueueFull
	}
	for _, n := range items {
		q.items <- n
	}
	return nil
}

// Dequeue は通知を1件取り出す。
func (q *MemoryQueue) Dequeue(ctx context.Context) (Notification, error) {
	// 終了した ctx では取り出さない
	if err := ctx.Err(); err != nil {
		return Notification{}, err
	}
	select {
	case <-ctx.Done():
		return Notification{}, ctx.Err()
	case n, ok := <-q.items:
		if !ok {
			return Notification{}, ErrQueueClosed
		}
		return n, nil
	}
}

// Close は受け付けを止める。複数回呼び出してもよい。
func (q *MemoryQueue) Close() error {
	q.mu.Lock()
	defer q.mu.Unlock()

	if !q.closed {
		q.closed = true
		close(q.items)
	}
	return nil
}

// Discard は残っている通知をすべて取り出して返す。受け付けも止める。
func (q *MemoryQueue) Discard() ([]Notification, error) {
	if err := q.Close(); err != nil {
		return nil, err
	}
	var rest []Notification
	for n := range q.items {
		rest = append(rest, n)
	}
	return rest, nil
}
