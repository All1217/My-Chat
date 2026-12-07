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

    /** 生成 Markdown 报告，表前先给终态、失败码与守卫分布。 */
    private static String markdown(EvalReport report) {
        StringBuilder builder = new StringBuilder();
        builder.append("# Agent Eval Report\n\n")
                .append("## 汇总\n\n")
                .append("- 用例：").append(report.rows().size()).append('\n')
                .append("- 终态分布：").append(distribution(report, "status")).append('\n')
                .append("- 失败码分布：").append(distribution(report, "failureCode")).append('\n')
                .append("- 降级交付：").append(degradedCount(report)).append('\n')
                .append("- 守卫规则：").append(guardDistribution(report)).append("\n\n")
                .append("| id | scenario | status | terminationReason | failureCode | degraded ")
                .append("| steps | tokens | guardRules | elapsedMs |\n")
                .append("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (EvalResult row : report.rows()) {
            Map<String, Object> metrics = row.result().metrics();
            builder.append("| ").append(row.evalCase().id())
                    .append(" | ").append(row.evalCase().scenario())
                    .append(" | ").append(row.result().status())
                    .append(" | ").append(text(metrics.get("terminationReason")))
                    .append(" | ").append(text(metrics.get("failureCode")))
                    .append(" | ").append(bool(metrics.get("degraded")))
                    .append(" | ").append(row.result().steps().size())
                    .append(" | ").append(number(metrics.get("tokenUsage")))
                    .append(" | ").append(String.join(", ", row.guardRules()))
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
            value.put("failureCode", text(metrics.get("failureCode")));
            value.put("degraded", Boolean.TRUE.equals(metrics.get("degraded")));
            value.put("steps", row.result().steps().size());
            value.put("tokens", number(metrics.get("tokenUsage")));
            value.put("guardRules", row.guardRules());
            value.put("elapsedMs", row.elapsedMs());
            rows.add(value);
        }
        return rows;
    }

    /** 按指定指标聚合分布，如 SUCCEEDED=12 / FAILED=3。 */
    private static String distribution(EvalReport report, String key) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (EvalResult row : report.rows()) {
            String value = "status".equals(key)
                    ? row.result().status().name()
                    : text(row.result().metrics().get(key));
            counts.merge(value.isBlank() ? "UNKNOWN" : value, 1, Integer::sum);
        }
        return joinCounts(counts);
    }

    /** 降级交付数。 */
    private static long degradedCount(EvalReport report) {
        return report.rows().stream()
                .filter(row -> Boolean.TRUE.equals(row.result().metrics().get("degraded")))
                .count();
    }

    /** 守卫规则分布。 */
    private static String guardDistribution(EvalReport report) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (EvalResult row : report.rows()) {
            for (String rule : row.guardRules()) {
                counts.merge(rule, 1, Integer::sum);
            }
        }
        return counts.isEmpty() ? "无" : joinCounts(counts);
    }

    /** 拼接计数。 */
    private static String joinCounts(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .reduce((left, right) -> left + " / " + right)
                .orElse("无");
    }

    /** 安全转文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 安全转布尔。 */
    private static boolean bool(Object value) {
        return Boolean.TRUE.equals(value);
    }

    /** 安全转整数。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
