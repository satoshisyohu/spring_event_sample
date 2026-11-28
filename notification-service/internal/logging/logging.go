// Package logging は Cloud Logging 向けのロガーを提供する。
package logging

import (
	"context"
	"io"
	"log/slog"

	"go.opentelemetry.io/otel/trace"
)

// New は Cloud Logging が解釈できる JSON 形式のロガーを返す。
// *Context のメソッドに渡した ctx にトレース情報がある場合は、ログに出力する。
// projectID を指定すると、Cloud Logging がログをトレースに関連付けられる形式にする。
func New(w io.Writer, projectID string) *slog.Logger {
	handler := slog.NewJSONHandler(w, &slog.HandlerOptions{ReplaceAttr: replaceAttr})
	return slog.New(traceHandler{Handler: handler, projectID: projectID})
}

// traceHandler は ctx のトレース情報をログに追加する。
// WithGroup の後のロガーでは、追加する項目もグループの中に入る。
type traceHandler struct {
	slog.Handler
	projectID string
}

// Handle はトレース情報を追加して出力する。
func (h traceHandler) Handle(ctx context.Context, r slog.Record) error {
	if sc := trace.SpanContextFromContext(ctx); sc.IsValid() {
		traceID := sc.TraceID().String()
		resource := traceID
		if h.projectID != "" {
			resource = "projects/" + h.projectID + "/traces/" + traceID
		}
		r.AddAttrs(
			// 手元と Cloud Logging で同じ条件で検索できるように、ID だけの項目も出力する
			slog.String("traceId", traceID),
			slog.String("logging.googleapis.com/trace", resource),
			slog.String("logging.googleapis.com/spanId", sc.SpanID().String()),
		)
	}
	return h.Handler.Handle(ctx, r)
}

// WithAttrs は属性を追加したハンドラーを返す。
func (h traceHandler) WithAttrs(attrs []slog.Attr) slog.Handler {
	return traceHandler{Handler: h.Handler.WithAttrs(attrs), projectID: h.projectID}
}

// WithGroup はグループを追加したハンドラーを返す。
func (h traceHandler) WithGroup(name string) slog.Handler {
	return traceHandler{Handler: h.Handler.WithGroup(name), projectID: h.projectID}
}

// replaceAttr は slog の標準のキーと値を Cloud Logging の形式に置き換える。
func replaceAttr(groups []string, a slog.Attr) slog.Attr {
	if len(groups) > 0 {
		return a
	}
	switch a.Key {
	case slog.MessageKey:
		a.Key = "message"
	case slog.LevelKey:
		// 同じキーを持つ独自の属性は置き換えない
		if level, ok := a.Value.Any().(slog.Level); ok {
			return slog.String("severity", severity(level))
		}
	}
	return a
}

func severity(level slog.Level) string {
	switch {
	case level >= slog.LevelError:
		return "ERROR"
	case level >= slog.LevelWarn:
		return "WARNING"
	case level >= slog.LevelInfo:
		return "INFO"
	default:
		return "DEBUG"
	}
}
