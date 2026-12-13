package com.mychat.agent.meta;

import com.mychat.entity.po.AgentPlanItem;
import com.mychat.mapper.AgentPlanItemMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 可更新待办账本：版本化落库 + 渲染进工作集。
 * <p>
 * 落库失败只告警不抛出（fail-open），账本永远有内存兜底，不能因为表问题打断 Run。
 */
@Component
public class PlanLedger {

    private static final Logger log = LoggerFactory.getLogger(PlanLedger.class);
    /** 渲染进工作集的最大字符数。 */
    private static final int RENDER_LIMIT = 600;
    /** 代码强制追加的自检项标题；只有交付前反思放行才会被判 PASS。 */
    public static final String SELF_CHECK_TITLE = "交付前自检";
    /** 自检项验收标准。 */
    private static final String SELF_CHECK_ACCEPTANCE = "结论有证据支撑，未解缺口已写明";

    private final AgentPlanItemMapper mapper;

    /** 注入账本 Mapper。 */
    public PlanLedger(AgentPlanItemMapper mapper) {
        this.mapper = mapper;
    }

    /** 读当前版本的账本；无账本或读库失败返回空快照。 */
    public Snapshot load(String runId) {
        try {
            int version = mapper.maxPlanVersion(runId);
            if (version <= 0) {
                return Snapshot.empty();
            }
            List<Item> items = new ArrayList<>();
            for (AgentPlanItem row : mapper.listByRunVersion(runId, version)) {
                items.add(new Item(version, row.getItemNo(), row.getTitle(), row.getAcceptance(),
                        row.getActionId(), Boolean.TRUE.equals(row.getNoTool()),
                        row.getStatus(), row.getVerdict(), row.getVerdictBy()));
            }
            return new Snapshot(version, items);
        } catch (RuntimeException exception) {
            log.warn("读取计划账本失败 runId={}: {}", runId, exception.getMessage());
            return Snapshot.empty();
        }
    }

    /**
     * 落一个新版本账本；自动追加代码强制的 SELF_CHECK 项。
     *
     * @return 新版本号；落库失败返回 0
     */
    public int save(String runId, List<MetaAssessment.PlanItemDraft> drafts) {
        try {
            int version = mapper.maxPlanVersion(runId) + 1;
            List<AgentPlanItem> rows = new ArrayList<>();
            int no = 1;
            for (MetaAssessment.PlanItemDraft draft : drafts) {
                rows.add(row(runId, version, no++, draft.title(), draft.acceptance(),
                        draft.actionId(), draft.noTool()));
            }
            rows.add(row(runId, version, no, SELF_CHECK_TITLE, SELF_CHECK_ACCEPTANCE,
                    null, true));
            for (AgentPlanItem row : rows) {
                mapper.insert(row);
            }
            return version;
        } catch (RuntimeException exception) {
            log.warn("落计划账本失败 runId={}: {}", runId, exception.getMessage());
            return 0;
        }
    }

    /** 重规划时把旧版本未完成项作废，保留历史可对照。 */
    public void supersede(String runId, int oldVersion, int newVersion) {
        try {
            mapper.dropVersion(runId, oldVersion, newVersion);
        } catch (RuntimeException exception) {
            log.warn("作废旧计划版本失败 runId={}: {}", runId, exception.getMessage());
        }
    }

    /** 回写一条计划项的判定结果。 */
    public void applyVerdict(String runId, Item item, PlanItemVerifier.Verdict verdict) {
        if (verdict == null || item == null) {
            return;
        }
        if (verdict.verdict().equals(item.verdict())) {
            return;
        }
        try {
            AgentPlanItem patch = new AgentPlanItem();
            patch.setId(itemId(runId, item.version(), item.no()));
            patch.setStatus("PASS".equals(verdict.verdict()) ? "DONE" : "RUNNING");
            patch.setVerdict(verdict.verdict());
            patch.setVerdictBy(verdict.by());
            patch.setUpdatedAt(LocalDateTime.now());
            mapper.updateById(patch);
        } catch (RuntimeException exception) {
            log.warn("回写计划项判定失败 runId={}: {}", runId, exception.getMessage());
        }
    }

    /** 构造一行账本。 */
    private static AgentPlanItem row(String runId, int version, int no, String title,
                                     String acceptance, String actionId, boolean noTool) {
        AgentPlanItem row = new AgentPlanItem();
        row.setId(itemId(runId, version, no));
        row.setRunId(runId);
        row.setPlanVersion(version);
        row.setItemNo(no);
        row.setTitle(truncate(title, 300));
        row.setAcceptance(acceptance == null ? "" : acceptance);
        row.setActionId(actionId == null || actionId.isBlank() ? null : actionId);
        row.setNoTool(noTool);
        row.setStatus("PENDING");
        row.setEvidenceIds(List.of());
        row.setUpdatedStep(0);
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        return row;
    }

    /** 账本行主键；长度受 runId 上限约束，不会超 64。 */
    private static String itemId(String runId, int version, int no) {
        String id = runId + "-p" + version + "-" + no;
        return id.length() <= 64 ? id : id.substring(id.length() - 64);
    }

    /** 标题截断。 */
    private static String truncate(String value, int limit) {
        String text = value == null ? "" : value.trim();
        return text.length() <= limit ? text : text.substring(0, limit);
    }

    /** 一条计划项快照。 */
    public record Item(int version, int no, String title, String acceptance, String actionId,
                       boolean noTool, String status, String verdict, String verdictBy) {
    }

    /** 一个版本的账本快照。 */
    public record Snapshot(int version, List<Item> items) {

        /** 空账本。 */
        public static Snapshot empty() {
            return new Snapshot(0, List.of());
        }

        /** 是否还没有账本。 */
        public boolean present() {
            return version > 0 && !items.isEmpty();
        }

        /** 已完成项数。 */
        public int done() {
            return (int) items.stream().filter(item -> "DONE".equals(item.status)
                    || "PASS".equals(item.verdict())).count();
        }

        /** 总项数。 */
        public int total() {
            return items.size();
        }

        /** 完成度；无账本时为 0。 */
        public double completion() {
            return total() == 0 ? 0 : (double) done() / total();
        }

        /** 渲染进工作集的一行文本；空账本返回空串。 */
        public String render() {
            if (!present()) {
                return "";
            }
            StringBuilder builder = new StringBuilder("计划与待办（v").append(version).append("）：\n");
            for (Item item : items) {
                boolean done = "DONE".equals(item.status) || "PASS".equals(item.verdict());
                builder.append(done ? "☑ " : "☐ ").append(item.no()).append(". ")
                        .append(item.title());
                if (item.acceptance() != null && !item.acceptance().isBlank()) {
                    builder.append("（验收：").append(item.acceptance()).append("）");
                }
                builder.append('\n');
            }
            return builder.length() <= RENDER_LIMIT
                    ? builder.toString() : builder.substring(0, RENDER_LIMIT) + "…";
        }
    }
}
