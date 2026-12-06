package com.mychat.agent.persistence;

import com.mychat.config.AgentApprovalProperties;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentApprovalMapper;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 审批生命周期：TTL 写入、过期拒绝与按 id 查询。 */
class AgentApprovalLifecycleTest {

    /** 创建审批时应写入过期时间。 */
    @Test
    void shouldSetExpiryWhenRequestingApproval() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        when(approvalMapper.selectOne(any())).thenReturn(null);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.requestApproval("run-1", 1, "paper_research", "key", "summary", "user");

        ArgumentCaptor<AgentApproval> captor = ArgumentCaptor.forClass(AgentApproval.class);
        verify(approvalMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(captor.getValue().getExpiresAt()).isAfter(LocalDateTime.now());
    }

    /** 过期审批即使被批准也应转为 EXPIRED。 */
    @Test
    void shouldExpirePendingApproval() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval approval = approval("PENDING");
        approval.setExpiresAt(LocalDateTime.now().minusHours(1));
        when(approvalMapper.selectById("approval-1")).thenReturn(approval);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        AgentApproval decided = repository.decideApproval("approval-1", true, "tester", "ok");

        assertThat(decided.getStatus()).isEqualTo("EXPIRED");
        ArgumentCaptor<AgentApproval> captor = ArgumentCaptor.forClass(AgentApproval.class);
        verify(approvalMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("EXPIRED");
    }

    /** 按 id 查询审批。 */
    @Test
    void shouldFindApprovalById() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval approval = approval("PENDING");
        when(approvalMapper.selectById("approval-1")).thenReturn(approval);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        assertThat(repository.findApprovalById("approval-1")).isSameAs(approval);
    }

    /** READ_ONLY 动作没有预建 step 时，审批前必须补建占位步骤并写入幂等键。 */
    @Test
    void shouldCreatePlaceholderStepForReadOnlyApproval() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        when(stepMapper.selectById(anyString())).thenReturn(null);
        when(approvalMapper.selectOne(any())).thenReturn(null);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.requestApproval("run-1", 1, "search", null, "summary", null);

        ArgumentCaptor<AgentRunStep> stepCaptor = ArgumentCaptor.forClass(AgentRunStep.class);
        verify(stepMapper).insert(stepCaptor.capture());
        assertThat(stepCaptor.getValue().getIdempotencyKey()).isNotBlank();
        ArgumentCaptor<AgentApproval> approvalCaptor =
                ArgumentCaptor.forClass(AgentApproval.class);
        verify(approvalMapper).insert(approvalCaptor.capture());
        assertThat(approvalCaptor.getValue().getIdempotencyKey()).isNotBlank();
    }

    /** 审批过期必须把 step 与 run 收口为 FAILED，避免永久悬挂。 */
    @Test
    void shouldFailRunWhenApprovalExpired() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval approval = approval("PENDING");
        approval.setExpiresAt(LocalDateTime.now().minusHours(1));
        when(approvalMapper.selectById("approval-1")).thenReturn(approval);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.decideApproval("approval-1", true, "tester", "ok");

        ArgumentCaptor<AgentRun> runCaptor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo("FAILED");
        ArgumentCaptor<AgentRunStep> stepCaptor = ArgumentCaptor.forClass(AgentRunStep.class);
        verify(stepMapper).updateById(stepCaptor.capture());
        assertThat(stepCaptor.getValue().getStatus()).isEqualTo("FAILED");
    }

    /** 明确拒绝必须把 step 与 run 收口为 FAILED。 */
    @Test
    void shouldFailRunWhenApprovalRejected() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval approval = approval("PENDING");
        when(approvalMapper.selectById("approval-1")).thenReturn(approval);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.decideApproval("approval-1", false, "tester", "no");

        ArgumentCaptor<AgentRun> runCaptor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo("FAILED");
        ArgumentCaptor<AgentRunStep> stepCaptor = ArgumentCaptor.forClass(AgentRunStep.class);
        verify(stepMapper).updateById(stepCaptor.capture());
        assertThat(stepCaptor.getValue().getStatus()).isEqualTo("FAILED");
    }

    /** 恢复时改选动作必须重置同 step 的审批，不能复用旧动作的批准。 */
    @Test
    void shouldResetApprovalWhenActionChanges() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval existing = approval("PENDING");
        existing.setActionId("write");
        existing.setIdempotencyKey("old-key");
        when(stepMapper.selectById(anyString())).thenReturn(new AgentRunStep());
        when(approvalMapper.selectOne(any())).thenReturn(existing);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.requestApproval("run-1", 1, "other", "new-key", "new summary", null);

        ArgumentCaptor<AgentApproval> captor = ArgumentCaptor.forClass(AgentApproval.class);
        verify(approvalMapper).updateById(captor.capture());
        assertThat(captor.getValue().getActionId()).isEqualTo("other");
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo("new-key");
        assertThat(captor.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(captor.getValue().getExpiresAt()).isAfter(LocalDateTime.now());
    }

    /** 已批准但过期的审批再次决策时必须收口为 EXPIRED/FAILED。 */
    @Test
    void shouldExpireApprovedApprovalOnDecide() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentApproval approval = approval("APPROVED");
        approval.setExpiresAt(LocalDateTime.now().minusHours(1));
        when(approvalMapper.selectById("approval-1")).thenReturn(approval);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        AgentApproval decided = repository.decideApproval("approval-1", true, "tester", "ok");

        assertThat(decided.getStatus()).isEqualTo("EXPIRED");
        ArgumentCaptor<AgentRun> runCaptor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper).updateById(runCaptor.capture());
        assertThat(runCaptor.getValue().getStatus()).isEqualTo("FAILED");
    }

    /** 恢复改选动作时 step 行必须同步 actionId。 */
    @Test
    void shouldUpdateStepActionWhenActionChanges() {
        AgentRunMapper runMapper = mock(AgentRunMapper.class);
        AgentRunStepMapper stepMapper = mock(AgentRunStepMapper.class);
        AgentApprovalMapper approvalMapper = mock(AgentApprovalMapper.class);
        AgentRunStep existing = new AgentRunStep();
        existing.setId("run-1-step-1");
        existing.setActionId("write");
        existing.setStatus("WAITING_APPROVAL");
        when(stepMapper.selectById("run-1-step-1")).thenReturn(existing);
        AgentRunRepository repository = new AgentRunRepository(
                runMapper, stepMapper, approvalMapper, new AgentApprovalProperties());

        repository.startStep("run-1", 1, "other", "instruction", "new-key");

        ArgumentCaptor<AgentRunStep> captor = ArgumentCaptor.forClass(AgentRunStep.class);
        verify(stepMapper).updateById(captor.capture());
        assertThat(captor.getValue().getActionId()).isEqualTo("other");
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo("new-key");
    }

    /** 创建最小审批实体。 */
    private AgentApproval approval(String status) {
        AgentApproval approval = new AgentApproval();
        approval.setId("approval-1");
        approval.setRunId("run-1");
        approval.setStepId("run-1-step-1");
        approval.setActionId("paper_research");
        approval.setStatus(status);
        return approval;
    }
}
