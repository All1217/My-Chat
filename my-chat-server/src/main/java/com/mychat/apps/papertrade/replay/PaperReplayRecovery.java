package com.mychat.apps.papertrade.replay;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时清理上次进程残留的回放运行。 */
@Component
@RequiredArgsConstructor
public class PaperReplayRecovery implements ApplicationRunner {

    private final PaperReplayService replayService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            replayService.recoverStaleRuns();
        } catch (Exception e) {
            // 启动恢复失败不影响应用启动
        }
    }
}
