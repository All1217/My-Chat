package com.mychat.apps.roleplay.creation;

import com.mychat.apps.roleplay.entity.vo.RoleplayCreationDraftVO;
import com.mychat.entity.po.AsyncJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 创作抽取 JobHandler：类型、refId 校验与草稿结果映射任务成败。 */
class RoleplayCreationJobHandlerTest {

    private RoleplayCreationService creationService;
    private RoleplayCreationJobHandler handler;

    @BeforeEach
    void setUp() {
        creationService = mock(RoleplayCreationService.class);
        handler = new RoleplayCreationJobHandler(creationService);
    }

    /** 类型与提交端一致。 */
    @Test
    void shouldDeclareJobType() {
        assertThat(handler.type()).isEqualTo(RoleplayCreationService.JOB_TYPE);
        assertThat(handler.type()).isEqualTo("roleplay_creation_extract");
    }

    /** refId 为空直接拒绝。 */
    @Test
    void shouldRejectMissingRefId() {
        AsyncJob job = new AsyncJob();
        job.setJobType(handler.type());
        assertThatThrownBy(() -> handler.execute(job))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("refId");
    }

    /** 草稿成功：正常返回。 */
    @Test
    void shouldCompleteWhenDraftSucceeded() throws Exception {
        AsyncJob job = job("d1");
        when(creationService.get("d1")).thenReturn(draft("d1", "SUCCEEDED", null));

        handler.execute(job);

        verify(creationService).run("d1");
    }

    /** 草稿失败：抛出错误信息，让异步任务标 FAILED。 */
    @Test
    void shouldThrowWhenDraftFailed() {
        AsyncJob job = job("d2");
        when(creationService.get("d2")).thenReturn(draft("d2", "FAILED", "模型未返回角色卡"));

        assertThatThrownBy(() -> handler.execute(job))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("模型未返回角色卡");
    }

    /** 任务行。 */
    private AsyncJob job(String draftId) {
        AsyncJob job = new AsyncJob();
        job.setId("job-1");
        job.setJobType(handler.type());
        job.setRefId(draftId);
        return job;
    }

    /** 草稿 VO。 */
    private RoleplayCreationDraftVO draft(String id, String status, String error) {
        return new RoleplayCreationDraftVO(id, status, "job-1", java.util.List.of("a.md"),
                null, error, null, null, null);
    }
}
