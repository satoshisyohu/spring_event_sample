package logging_test

import (
	"bytes"
	"context"
	"encoding/json"
	"log/slog"
	"testing"
	"time"

	"github.com/satoshisyohu/spring_event_sample/notification-service/internal/logging"
)

func TestNew(t *testing.T) {
	tests := []struct {
		name         string
		level        slog.Level
		wantSeverity string
	}{
		{name: "info", level: slog.LevelInfo, wantSeverity: "INFO"},
		{name: "warn は WARNING になる", level: slog.LevelWarn, wantSeverity: "WARNING"},
		{name: "error", level: slog.LevelError, wantSeverity: "ERROR"},
		{name: "error より上", level: slog.LevelError + 4, wantSeverity: "ERROR"},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			var buf bytes.Buffer

			logging.New(&buf).Log(context.Background(), tt.level, "本文", slog.String("key", "value"))

			var got map[string]any
			if err := json.Unmarshal(buf.Bytes(), &got); err != nil {
				t.Fatalf("Unmarshal: %v: %s", err, buf.String())
			}
			for key, want := range map[string]any{"severity": tt.wantSeverity, "message": "本文", "key": "value"} {
				if got[key] != want {
					t.Errorf("%s = %v, want %v", key, got[key], want)
				}
			}
			for _, key := range []string{"level", "msg"} {
				if _, ok := got[key]; ok {
					t.Errorf("%s should be renamed: %s", key, buf.String())
				}
			}
			timestamp, _ := got["time"].(string)
			if _, err := time.Parse(time.RFC3339Nano, timestamp); err != nil {
				t.Errorf("time = %q: %v", timestamp, err)
			}
		})
	}
}

func TestNewKeepsUserAttributeNamedLevel(t *testing.T) {
	var buf bytes.Buffer

	logging.New(&buf).Info("本文", slog.String("level", "gold"))

	var got map[string]any
	if err := json.Unmarshal(buf.Bytes(), &got); err != nil {
		t.Fatalf("Unmarshal: %v: %s", err, buf.String())
	}
	if got["level"] != "gold" || got["severity"] != "INFO" {
		t.Errorf("log = %v", got)
	}
}
