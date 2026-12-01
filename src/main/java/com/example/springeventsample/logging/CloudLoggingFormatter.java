package com.example.springeventsample.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.logging.structured.StructuredLogFormatter;
import org.springframework.core.env.Environment;

import java.io.UncheckedIOException;
import java.util.LinkedHashMap;

/**
 * Cloud Logging が解釈できる JSON 形式でログを出力する
 * <p>
 * logging.structured.format.console にこのクラス名を指定すると使う。Cloud Run で指定する
 */
public class CloudLoggingFormatter implements StructuredLogFormatter<ILoggingEvent> {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    // 指定すると、Cloud Logging がログをトレースに関連付けられる形式にする
    private final String projectId;

    public CloudLoggingFormatter(Environment environment) {
        this.projectId = environment.getProperty("GOOGLE_CLOUD_PROJECT", "");
    }

    @Override
    public String format(ILoggingEvent event) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("time", event.getInstant().toString());
        entry.put("severity", severity(event));
        entry.put("message", event.getFormattedMessage());
        entry.put("logger", event.getLoggerName());
        entry.put("thread", event.getThreadName());

        var traceId = event.getMDCPropertyMap().get("traceId");
        if (traceId != null && !traceId.isEmpty()) {
            // 通知サービスと同じ項目名にする
            entry.put("traceId", traceId);
            entry.put("logging.googleapis.com/trace",
                    projectId.isEmpty() ? traceId : "projects/" + projectId + "/traces/" + traceId);
            var spanId = event.getMDCPropertyMap().get("spanId");
            if (spanId != null) {
                entry.put("logging.googleapis.com/spanId", spanId);
            }
        }
        if (event.getThrowableProxy() != null) {
            // 例外は同じ行にまとめる
            entry.put("stack_trace", ThrowableProxyUtil.asString(event.getThrowableProxy()));
        }

        try {
            return OBJECT_MAPPER.writeValueAsString(entry) + "\n";
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String severity(ILoggingEvent event) {
        return switch (event.getLevel().toString()) {
            case "ERROR" -> "ERROR";
            case "WARN" -> "WARNING";
            case "INFO" -> "INFO";
            default -> "DEBUG";
        };
    }
}
