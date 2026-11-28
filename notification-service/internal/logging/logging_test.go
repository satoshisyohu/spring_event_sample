package logging_test

import (
	"bytes"
	"context"
	"encoding/json"
	"log/slog"
	"testing"
	"time"

	"go.opentelemetry.io/otel/trace"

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

			logging.New(&buf, "").Log(context.Background(), tt.level, "本文", slog.String("key", "value"))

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

	logging.New(&buf, "").Info("本文", slog.String("level", "gold"))

	var got map[string]any
	if err := json.Unmarshal(buf.Bytes(), &got); err != nil {
		t.Fatalf("Unmarshal: %v: %s", err, buf.String())
	}
	if got["level"] != "gold" || got["severity"] != "INFO" {
		t.Errorf("log = %v", got)
	}
}

func TestNewAddsTrace(t *testing.T) {
	sc := trace.NewSpanContext(trace.SpanContextConfig{
		TraceID: trace.TraceID{0x4b, 0xf9, 0x2f, 0x35, 0x77, 0xb3, 0x4d, 0xa6, 0xa3, 0xce, 0x92, 0x9d, 0x0e, 0x0e, 0x47, 0x36},
		SpanID:  trace.SpanID{0x00, 0xf0, 0x67, 0xaa, 0x0b, 0xa9, 0x02, 0xb7},
	})
	const traceID, spanID = "4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7"

	tests := []struct {
		name      string
		projectID string
		ctx       context.Context
		want      map[string]any
	}{
		{
			name:      "プロジェクト ID がある",
			projectID: "sample-project",
			ctx:       trace.ContextWithSpanContext(context.Background(), sc),
			want: map[string]any{
				"traceId":                       traceID,
				"logging.googleapis.com/trace":  "projects/sample-project/traces/" + traceID,
				"logging.googleapis.com/spanId": spanID,
			},
		},
		{
			name: "プロジェクト ID がない",
			ctx:  trace.ContextWithSpanContext(context.Background(), sc),
			want: map[string]any{
				"traceId":                       traceID,
				"logging.googleapis.com/trace":  traceID,
				"logging.googleapis.com/spanId": spanID,
			},
		},
		{
			name:      "トレース情報がない",
			projectID: "sample-project",
			ctx:       context.Background(),
			want: map[string]any{
				"traceId":                       nil,
				"logging.googleapis.com/trace":  nil,
				"logging.googleapis.com/spanId": nil,
			},
		},
	}

	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			var buf bytes.Buffer

			// With で作ったロガーでも、トレース情報を出力する
			logging.New(&buf, tt.projectID).With(slog.String("key", "value")).InfoContext(tt.ctx, "本文")

			var got map[string]any
			if err := json.Unmarshal(buf.Bytes(), &got); err != nil {
				t.Fatalf("Unmarshal: %v: %s", err, buf.String())
			}
			for key, want := range tt.want {
				if got[key] != want {
					t.Errorf("%s = %v, want %v", key, got[key], want)
				}
			}
		})
	}
}
