package com.mychat.agent.memory.longterm;

import com.mychat.agent.memory.RunWorkingMemory;
import com.mychat.agent.memory.WorkingMemoryStore;
import com.mychat.entity.po.PerformanceHistory;
import com.mychat.entity.po.ScenarioState;
import com.mychat.entity.po.UserProfile;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.session.Session;
import org.springframework.ai.session.SessionService;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 记忆门面单测：三个视图的委派与兜底、长期记忆聚合、删除转调。 */
class DefaultMemoryFacadeTest {

    private final SessionService sessionService = mock(SessionService.class);
    private final WorkingMemoryStore workingMemoryStore = mock(WorkingMemoryStore.class);
    private final LongTermMemoryService longTermMemoryService = mock(LongTermMemoryService.class);
    private final DefaultMemoryFacade facade =
            new DefaultMemoryFacade(sessionService, workingMemoryStore, longTermMemoryService);

    /** 会话不存在：返回空列表且不读事件。 */
    @Test
    void dialogueViewShouldReturnEmptyWhenSessionMissing() {
        when(sessionService.findById("missing")).thenReturn(null);

        assertThat(facade.dialogueView("missing")).isEmpty();
        verify(sessionService, never()).getActiveMessages(anyString());
    }

    /** 会话存在：原样返回活动视图消息。 */
    @Test
    void dialogueViewShouldReturnActiveMessages() {
        when(sessionService.findById("s-1")).thenReturn(Session.builder().id("s-1").build());
        List<Message> messages = List.of(new UserMessage("你好"), new AssistantMessage("在的"));
        when(sessionService.getActiveMessages("s-1")).thenReturn(messages);

        assertThat(facade.dialogueView("s-1")).containsExactlyElementsOf(messages);
    }

    /** 空会话标识直接返回空，不触 SessionService。 */
    @Test
    void dialogueViewShouldReturnEmptyForBlankId() {
        assertThat(facade.dialogueView("   ")).isEmpty();
        verifyNoInteractions(sessionService);
    }

    /** 会话标识去空白后再查。 */
    @Test
    void dialogueViewShouldTrimSessionId() {
        when(sessionService.findById("s-1")).thenReturn(Session.builder().id("s-1").build());
        when(sessionService.getActiveMessages("s-1")).thenReturn(List.of(new UserMessage("hi")));

        assertThat(facade.dialogueView(" s-1 ")).hasSize(1);
        verify(sessionService).findById("s-1");
        verify(sessionService).getActiveMessages("s-1");
    }

    /** 运行记忆直接返回存储实现的对象。 */
    @Test
    void runMemoryShouldReturnStoreMemory() {
        RunWorkingMemory memory = new RunWorkingMemory("run-1");
        when(workingMemoryStore.load("run-1")).thenReturn(memory);

        assertThat(facade.runMemory(" run-1 ")).isSameAs(memory);
        verify(workingMemoryStore).load("run-1");
    }

    /** 存储返回 null 时给空记忆，不把 null 抛给调用方。 */
    @Test
    void runMemoryShouldFallbackWhenStoreReturnsNull() {
        when(workingMemoryStore.load("run-1")).thenReturn(null);

        RunWorkingMemory memory = facade.runMemory("run-1");

        assertThat(memory).isNotNull();
        assertThat(memory.runId()).isEqualTo("run-1");
    }

    /** 空 runId 不查库，直接返回空记忆。 */
    @Test
    void runMemoryShouldReturnEmptyForBlankId() {
        RunWorkingMemory memory = facade.runMemory(null);

        assertThat(memory.runId()).isEmpty();
        verifyNoInteractions(workingMemoryStore);
    }

    /** 长期记忆：三类数据聚合成一个快照，并按默认条数取最近表现。 */
    @Test
    void longTermShouldAggregateThreeSources() {
        UserProfile profile = new UserProfile();
        profile.setId("p-1");
        profile.setUserKey("u-1");
        ScenarioState state = new ScenarioState();
        state.setId("s-1");
        state.setUserKey("u-1");
        state.setScenario("MAIN_CHAT");
        state.setVersion(2);
        PerformanceHistory history = new PerformanceHistory();
        history.setId("h-1");
        when(longTermMemoryService.profile("u-1")).thenReturn(Optional.of(profile));
        when(longTermMemoryService.state("u-1", "MAIN_CHAT")).thenReturn(Optional.of(state));
        when(longTermMemoryService.recentPerformance("u-1", "MAIN_CHAT",
                DefaultMemoryFacade.DEFAULT_RECENT_PERFORMANCE)).thenReturn(List.of(history));

        LongTermSnapshot snapshot = facade.longTerm(" u-1 ", " MAIN_CHAT ");

        assertThat(snapshot.isEmpty()).isFalse();
        assertThat(snapshot.profile()).contains(profile);
        assertThat(snapshot.state()).contains(state);
        assertThat(snapshot.recentPerformance()).containsExactly(history);
        verify(longTermMemoryService).recentPerformance("u-1", "MAIN_CHAT",
                DefaultMemoryFacade.DEFAULT_RECENT_PERFORMANCE);
    }

    /** 无任何记录：返回空快照（各字段为空，不为 null）。 */
    @Test
    void longTermShouldReturnEmptySnapshotWhenNoRecords() {
        when(longTermMemoryService.profile("u-2")).thenReturn(Optional.empty());
        when(longTermMemoryService.state("u-2", "MAIN_CHAT")).thenReturn(Optional.empty());
        when(longTermMemoryService.recentPerformance("u-2", "MAIN_CHAT",
                DefaultMemoryFacade.DEFAULT_RECENT_PERFORMANCE)).thenReturn(List.of());

        LongTermSnapshot snapshot = facade.longTerm("u-2", "MAIN_CHAT");

        assertThat(snapshot.isEmpty()).isTrue();
        assertThat(snapshot.profile()).isEmpty();
        assertThat(snapshot.state()).isEmpty();
        assertThat(snapshot.recentPerformance()).isEmpty();
    }

    /** 空标识：返回空快照且不触长期记忆服务。 */
    @Test
    void longTermShouldReturnEmptySnapshotForBlankInputs() {
        assertThat(facade.longTerm(" ", "MAIN_CHAT").isEmpty()).isTrue();
        assertThat(facade.longTerm("u-1", null).isEmpty()).isTrue();
        verifyNoInteractions(longTermMemoryService);
    }

    /** 删除用户转调长期记忆服务。 */
    @Test
    void deleteUserShouldDelegateToService() {
        facade.deleteUser("u-1");

        verify(longTermMemoryService).deleteUser("u-1");
    }
}
