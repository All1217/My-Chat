package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把评测结果写成人读 Markdown 与机读 JSON。 */
public final class EvalReportWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private EvalReportWriter() {
    }

    /** 写入 report.md 与 report.json。 */
    public static void write(EvalReport report, Path directory) throws IOException {
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("report.md"), markdown(report),
                StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("report.json"),
                MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(json(report)),
                StandardCharsets.UTF_8);
    }

    /** 生成 Markdown 报告。 */
    private static String markdown(EvalReport report) {
        StringBuilder builder = new StringBuilder();
        builder.append("# Agent Eval Report\n\n")
                .append("| id | scenario | status | terminationReason | steps | tokens | elapsedMs |\n")
                .append("| --- | --- | --- | --- | --- | --- | --- |\n");
        for (EvalResult row : report.rows()) {
            Map<String, Object> metrics = row.result().metrics();
            builder.append("| ").append(row.evalCase().id())
                    .append(" | ").append(row.evalCase().scenario())
                    .append(" | ").append(row.result().status())
                    .append(" | ").append(text(metrics.get("terminationReason")))
                    .append(" | ").append(row.result().steps().size())
                    .append(" | ").append(number(metrics.get("tokenUsage")))
                    .append(" | ").append(row.elapsedMs())
                    .append(" |\n");
        }
        return builder.toString();
    }

    /** 生成机读 JSON。 */
    private static List<Map<String, Object>> json(EvalReport report) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (EvalResult row : report.rows()) {
            Map<String, Object> metrics = row.result().metrics();
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", row.evalCase().id());
            value.put("scenario", row.evalCase().scenario());
            value.put("layer", row.evalCase().layer());
            value.put("status", row.result().status().name());
            value.put("terminationReason", text(metrics.get("terminationReason")));
            value.put("steps", row.result().steps().size());
            value.put("tokens", number(metrics.get("tokenUsage")));
            value.put("elapsedMs", row.elapsedMs());
            rows.add(value);
        }
        return rows;
    }

    /** 安全转文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 安全转整数。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
