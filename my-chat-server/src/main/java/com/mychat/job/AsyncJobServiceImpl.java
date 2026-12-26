package com.mychat.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.mychat.entity.po.AsyncJob;
import com.mychat.mapper.AsyncJobMapper;
import com.mychat.vo.AsyncJobHistoryPageVO;
import com.mychat.vo.AsyncJobVO;
import com.mychat.vo.TextExportVO;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 异步任务的「前台窗口」。
 * <p>
 * 业务只跟本类打交道：提交任务、查还在跑的任务、启动时清理僵尸任务。
 * 真正干活交给 {@link AsyncJobDispatcher}，推给浏览器交给 {@link com.mychat.job.JobEventHub}。
 * <p>
 * {@code submit} 写入数据库后立刻返回，不会等 Handler 跑完，所以 HTTP 不会被向量化这类慢活堵住。
 */
@Slf4j
@Service
@AllArgsConstructor
public class AsyncJobServiceImpl extends ServiceImpl<AsyncJobMapper, AsyncJob> implements AsyncJobService {

    private static final DateTimeFormatter HISTORY_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final AsyncJobMapper asyncJobMapper;
    private final AsyncJobDispatcher asyncJobDispatcher;
    private final JobEventHub jobEventHub;

    @Override
    public AsyncJobVO submit(String jobType, String title, String refId, String payload) {
        return submit(jobType, title, refId, payload, true);
    }

    /**
     * 登记一条新任务并交给后台去跑。
     * <p>
     * 先校验、再 insert（状态 PENDING）。若调用方还在事务里，等提交后再 dispatch，
     * 避免工作线程读到未提交的任务并直接放弃。最后把记录返回给调用方（此时多半还是 PENDING）。
     *
     * @param jobType          业务类型，要和某个 {@code JobHandler.type()} 对得上
     * @param title            用户看见的通知标题
     * @param refId            业务主键，例如文档 ID，没有就传 null
     * @param payload          Handler 要用的 JSON 入参，没有就传 null
     * @param notifyOnSuccess  成功是否弹窗+音效；失败始终提醒
     */
    @Override
    public AsyncJobVO submit(String jobType, String title, String refId, String payload, boolean notifyOnSuccess) {
        if (!StringUtils.hasText(jobType)) {
            throw new IllegalArgumentException("jobType 不能为空");
        }
        if (!StringUtils.hasText(title)) {
            throw new IllegalArgumentException("title 不能为空");
        }
        AsyncJob job = new AsyncJob();
        job.setId(UUID.randomUUID().toString());
        job.setJobType(jobType.trim());
        job.setStatus(AsyncJob.STATUS_PENDING);
        job.setTitle(title.trim());
        job.setRefId(StringUtils.hasText(refId) ? refId.trim() : null);
        job.setPayload(payload);
        job.setNotifyOnSuccess(notifyOnSuccess);
        asyncJobMapper.insert(job);
        log.info("提交任务 id={} type={} title={}", job.getId(), job.getJobType(), job.getTitle());
        dispatchAfterCommit(job.getId());
        return AsyncJobMapperSupport.toVo(job);
    }

    /** 事务未提交时工作线程看不到新行，所以推迟到 afterCommit。没有事务则立刻调度。 */
    private void dispatchAfterCommit(String jobId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            asyncJobDispatcher.dispatch(jobId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                asyncJobDispatcher.dispatch(jobId);
            }
        });
    }

    /**
     * 列出还没结束的任务（PENDING / RUNNING）。
     * 前端刷新页面后先调这个补洞，因为 SSE 只推「连上之后」的新变化。
     */
    @Override
    public List<AsyncJobVO> listActive() {
        LambdaQueryWrapper<AsyncJob> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(AsyncJob::getStatus, AsyncJob.STATUS_PENDING, AsyncJob.STATUS_RUNNING)
                .orderByDesc(AsyncJob::getCreatedAt);
        return asyncJobMapper.selectList(wrapper).stream()
                .map(AsyncJobMapperSupport::toVo)
                .toList();
    }

    /** 更新进度字段并推送同一 job SSE 事件；终态/重复内容跳过。 */
    @Override
    public void updateProgress(String jobId, Integer progress, String currentStep, String progressText) {
        if (!StringUtils.hasText(jobId)) {
            return;
        }
        int percent = progress == null ? 0 : Math.max(0, Math.min(100, progress));
        String step = truncate(currentStep, 200);
        String text = truncate(progressText, 500);
        AsyncJob current = asyncJobMapper.selectById(jobId);
        if (current == null || AsyncJob.isTerminal(current.getStatus())) {
            return;
        }
        if (Objects.equals(current.getProgress(), percent)
                && Objects.equals(current.getCurrentStep(), step)
                && Objects.equals(current.getProgressText(), text)) {
            return;
        }
        LambdaUpdateWrapper<AsyncJob> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(AsyncJob::getId, jobId)
                .in(AsyncJob::getStatus, AsyncJob.STATUS_PENDING, AsyncJob.STATUS_RUNNING)
                .set(AsyncJob::getProgress, percent)
                .set(AsyncJob::getCurrentStep, step)
                .set(AsyncJob::getProgressText, text)
                .set(AsyncJob::getUpdatedAt, LocalDateTime.now());
        if (asyncJobMapper.update(null, wrapper) > 0) {
            AsyncJob latest = asyncJobMapper.selectById(jobId);
            if (latest != null) {
                jobEventHub.emit(AsyncJobMapperSupport.toVo(latest));
            }
        }
    }

    /** 最近任务（含终态），供全局任务面板查看历史。 */
    @Override
    public List<AsyncJobVO> listRecent(int limit) {
        int n = Math.max(1, Math.min(50, limit));
        LambdaQueryWrapper<AsyncJob> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByDesc(AsyncJob::getCreatedAt).last("LIMIT " + n);
        return asyncJobMapper.selectList(wrapper).stream()
                .map(AsyncJobMapperSupport::toVo)
                .toList();
    }

    /** 终态任务历史分页，筛选条件与导出共用同一套查询口径。 */
    @Override
    public AsyncJobHistoryPageVO listHistory(int page, int size, String status, String jobType, String keyword) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(100, size));
        String normalizedStatus = normalizeHistoryStatus(status);
        String normalizedJobType = trimToNull(jobType);
        String normalizedKeyword = trimToNull(keyword);
        long total = asyncJobMapper.selectCount(
                historyQuery(normalizedStatus, normalizedJobType, normalizedKeyword, false));
        LambdaQueryWrapper<AsyncJob> pageQuery = historyQuery(normalizedStatus, normalizedJobType, normalizedKeyword);
        long offset = (long) (safePage - 1) * safeSize;
        pageQuery.last("LIMIT " + safeSize + " OFFSET " + offset);
        List<AsyncJobVO> records = asyncJobMapper.selectList(pageQuery).stream()
                .map(AsyncJobMapperSupport::toVo)
                .toList();
        return new AsyncJobHistoryPageVO(records, total, safePage, safeSize, historyJobTypes());
    }

    /** 导出匹配筛选条件的全部历史任务，支持 csv 与 txt。 */
    @Override
    public TextExportVO exportHistory(String format, String status, String jobType, String keyword) {
        String fmt = format == null ? "csv" : format.trim().toLowerCase(Locale.ROOT);
        if (!"csv".equals(fmt) && !"txt".equals(fmt)) {
            throw new IllegalArgumentException("format 仅支持 csv 或 txt");
        }
        List<AsyncJobVO> rows = asyncJobMapper.selectList(historyQuery(
                        normalizeHistoryStatus(status), trimToNull(jobType), trimToNull(keyword))).stream()
                .map(AsyncJobMapperSupport::toVo)
                .toList();
        String timestamp = LocalDateTime.now().format(FILE_TS);
        if ("csv".equals(fmt)) {
            return new TextExportVO("async-jobs_" + timestamp + ".csv",
                    "text/csv;charset=utf-8", buildHistoryCsv(rows));
        }
        return new TextExportVO("async-jobs_" + timestamp + ".txt",
                "text/plain;charset=utf-8", buildHistoryTxt(rows));
    }

    /** 构造历史任务查询：默认仅终态；状态、类型、关键词均可选。 */
    private LambdaQueryWrapper<AsyncJob> historyQuery(String status, String jobType, String keyword) {
        return historyQuery(status, jobType, keyword, true);
    }

    /** 构造历史任务查询；计数查询不需要 ORDER BY（PostgreSQL 聚合计数会拒绝）。 */
    private LambdaQueryWrapper<AsyncJob> historyQuery(String status, String jobType, String keyword,
                                                       boolean ordered) {
        LambdaQueryWrapper<AsyncJob> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(AsyncJob::getStatus, status);
        } else {
            wrapper.in(AsyncJob::getStatus, AsyncJob.STATUS_SUCCEEDED, AsyncJob.STATUS_FAILED);
        }
        if (jobType != null) {
            wrapper.eq(AsyncJob::getJobType, jobType);
        }
        if (keyword != null) {
            wrapper.and(q -> q.like(AsyncJob::getTitle, keyword)
                    .or().like(AsyncJob::getId, keyword)
                    .or().like(AsyncJob::getErrorMessage, keyword));
        }
        if (ordered) {
            wrapper.orderByDesc(AsyncJob::getCreatedAt).orderByDesc(AsyncJob::getId);
        }
        return wrapper;
    }

    /** 校验并归一历史状态筛选；非法状态直接提示。 */
    private static String normalizeHistoryStatus(String status) {
        String value = trimToNull(status);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!AsyncJob.STATUS_SUCCEEDED.equals(upper) && !AsyncJob.STATUS_FAILED.equals(upper)) {
            throw new IllegalArgumentException("status 仅支持 SUCCEEDED 或 FAILED");
        }
        return upper;
    }

    /** 历史任务类型去重列表，供前端筛选器使用。 */
    private List<String> historyJobTypes() {
        List<Object> raw = asyncJobMapper.selectObjs(new QueryWrapper<AsyncJob>()
                .select("DISTINCT job_type")
                .in("status", AsyncJob.STATUS_SUCCEEDED, AsyncJob.STATUS_FAILED)
                .isNotNull("job_type")
                .orderByAsc("job_type"));
        List<String> types = new ArrayList<>();
        for (Object item : raw == null ? List.of() : raw) {
            String value = item == null ? "" : String.valueOf(item);
            if (StringUtils.hasText(value) && !types.contains(value)) {
                types.add(value);
            }
        }
        return types;
    }

    /** 历史任务 CSV：带 BOM，空结果也保留表头。 */
    private static String buildHistoryCsv(List<AsyncJobVO> rows) {
        String[] headers = {"id", "jobType", "title", "status", "refId", "progress",
                "currentStep", "progressText", "errorMessage", "createdAt", "updatedAt", "finishedAt"};
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append(String.join(",", headers)).append("\r\n");
        for (AsyncJobVO row : rows) {
            Object[] values = {row.getId(), row.getJobType(), row.getTitle(), row.getStatus(),
                    row.getRefId(), row.getProgress(), row.getCurrentStep(), row.getProgressText(),
                    row.getErrorMessage(), row.getCreatedAt(), row.getUpdatedAt(), row.getFinishedAt()};
            for (int i = 0; i < values.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(csvValue(values[i]));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    /** 历史任务 TXT：逐任务分区展示，空结果给明确提示。 */
    private static String buildHistoryTxt(List<AsyncJobVO> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("后台任务历史日志\n");
        sb.append("导出时间：").append(LocalDateTime.now().format(HISTORY_TS)).append('\n');
        sb.append("记录数：").append(rows.size()).append("\n\n");
        if (rows.isEmpty()) {
            sb.append("(0 records)\n");
            return sb.toString();
        }
        int index = 1;
        for (AsyncJobVO row : rows) {
            sb.append("===== [").append(index++).append("] ")
                    .append(nvl(row.getTitle())).append(" (").append(nvl(row.getId())).append(") =====\n");
            appendTxtField(sb, "类型", row.getJobType());
            appendTxtField(sb, "状态", row.getStatus());
            appendTxtField(sb, "关联ID", row.getRefId());
            appendTxtField(sb, "进度", row.getProgress());
            appendTxtField(sb, "当前步骤", row.getCurrentStep());
            appendTxtField(sb, "进度文本", row.getProgressText());
            appendTxtField(sb, "错误信息", row.getErrorMessage());
            appendTxtField(sb, "创建时间", row.getCreatedAt());
            appendTxtField(sb, "更新时间", row.getUpdatedAt());
            appendTxtField(sb, "结束时间", row.getFinishedAt());
            sb.append('\n');
        }
        return sb.toString();
    }

    private static void appendTxtField(StringBuilder sb, String label, Object value) {
        sb.append(label).append("：").append(value == null ? "" : String.valueOf(value)).append('\n');
    }

    private static String csvValue(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value);
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }

    private static String nvl(String value) {
        return value == null ? "" : value;
    }

    private static String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /**
     * 把太久没动静的未完成任务标成失败。
     * 进程中途挂了时，库里会留下永远 PENDING/RUNNING 的行；启动时扫一遍，避免僵尸任务占着。
     *
     * @param olderThan 超过此时长未更新就视为卡住
     * @return 这次改掉了几条
     */
    @Override
    public int failStaleJobs(Duration olderThan) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = now.minus(olderThan);
        // updated_at 为空的旧数据也要能被回收（原逻辑只比较 < cutoff，NULL 永远不会命中）
        LambdaQueryWrapper<AsyncJob> query = new LambdaQueryWrapper<>();
        query.in(AsyncJob::getStatus, AsyncJob.STATUS_PENDING, AsyncJob.STATUS_RUNNING)
                .and(w -> w.isNull(AsyncJob::getUpdatedAt).or().lt(AsyncJob::getUpdatedAt, cutoff));
        List<AsyncJob> staleRows = asyncJobMapper.selectList(query);
        if (staleRows == null || staleRows.isEmpty()) {
            return 0;
        }
        LambdaUpdateWrapper<AsyncJob> wrapper = new LambdaUpdateWrapper<>();
        wrapper.in(AsyncJob::getStatus, AsyncJob.STATUS_PENDING, AsyncJob.STATUS_RUNNING)
                .and(w -> w.isNull(AsyncJob::getUpdatedAt).or().lt(AsyncJob::getUpdatedAt, cutoff))
                .set(AsyncJob::getStatus, AsyncJob.STATUS_FAILED)
                .set(AsyncJob::getErrorMessage, "任务超时未完成（进程重启或卡住）")
                .set(AsyncJob::getFinishedAt, now)
                .set(AsyncJob::getUpdatedAt, now);
        int n = asyncJobMapper.update(null, wrapper);
        if (n > 0) {
            log.warn("已将 {} 条过期任务标为 FAILED cutoff={}", n, cutoff);
            // 通知前端把任务从「进行中」移除（SSE 只推增量，重连/轮询兜底在前端）
            for (AsyncJob row : staleRows) {
                row.setStatus(AsyncJob.STATUS_FAILED);
                row.setErrorMessage("任务超时未完成（进程重启或卡住）");
                row.setFinishedAt(now);
                row.setUpdatedAt(now);
                jobEventHub.emit(AsyncJobMapperSupport.toVo(row));
            }
        }
        return n;
    }

    /** 安全截断进度字段。 */
    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
