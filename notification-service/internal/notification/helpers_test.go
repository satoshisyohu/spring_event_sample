package notification_test

import (
	"bytes"
	"context"
	"encoding/json"
	"strings"
	"sync"
	"testing"

	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/notification"
)

// syncBuffer は並行して読み書きできるログの出力先。
type syncBuffer struct {
	mu  sync.Mutex
	buf bytes.Buffer
}

func (b *syncBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.Write(p)
}

func (b *syncBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.String()
}

// logEntries は message が一致するログを返す。
func logEntries(t *testing.T, b *syncBuffer, message string) []map[string]any {
	t.Helper()
	var entries []map[string]any
	for line := range strings.Lines(b.String()) {
		var entry map[string]any
		if err := json.Unmarshal([]byte(line), &entry); err != nil {
			t.Fatalf("Unmarshal: %v: %s", err, line)
		}
		if entry["message"] == message {
			entries = append(entries, entry)
		}
	}
	return entries
}

type senderFunc func(context.Context, notification.Notification) error

func (f senderFunc) Send(ctx context.Context, n notification.Notification) error { return f(ctx, n) }
