package com.mychat.agent.eval;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * 统一统计窗口：上海自然日 [today-(days-1) 00:00, now]。
 * <p>
 * 运行事实、趋势、评估与事故查询共用同一窗口，保证 totals == Σtrend。
 */
public record EvaluationWindow(int days, LocalDate startDate, LocalDate endDate,
                               LocalDateTime from, LocalDateTime to) {

    /** 统一时区：Asia/Shanghai。 */
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 按当前时间创建窗口。 */
    public static EvaluationWindow of(int days) {
        return of(days, LocalDateTime.now(ZONE));
    }

    /** 按给定“当前时间”创建窗口，便于测试跨日边界。 */
    public static EvaluationWindow of(int days, LocalDateTime now) {
        int normalized = normalizeDays(days);
        LocalDate today = now.toLocalDate();
        LocalDate start = today.minusDays(normalized - 1L);
        return new EvaluationWindow(normalized, start, today,
                start.atStartOfDay(), now);
    }

    /** 窗口只允许 7 天或 30 天，其他值回落 7。 */
    public static int normalizeDays(int days) {
        return days == 30 ? 30 : 7;
    }

    /** 窗口覆盖的自然日列表（从最早到今天，含两端）。 */
    public List<LocalDate> dates() {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate day = startDate; !day.isAfter(endDate); day = day.plusDays(1)) {
            out.add(day);
        }
        return out;
    }

    /** 时间是否落在窗口内（含边界）。 */
    public boolean contains(LocalDateTime time) {
        return time != null && !time.isBefore(from) && !time.isAfter(to);
    }

    /** 取某一时刻对应的上海自然日。 */
    public LocalDate dateOf(LocalDateTime time) {
        return time == null ? null : time.atZone(ZONE).toLocalDate();
    }
}
