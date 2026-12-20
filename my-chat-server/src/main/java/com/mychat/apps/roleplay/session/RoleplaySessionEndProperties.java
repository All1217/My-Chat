package com.mychat.apps.roleplay.session;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 角色主动结束对话的判定配置。 */
@Data
@Component
@ConfigurationProperties(prefix = "roleplay.session.end")
public class RoleplaySessionEndProperties {

    /** 总开关；关闭时不做结束判定，不产生额外 LLM 调用。 */
    private boolean enabled = true;

    /** 最少完成的角色回合数；达到后才会判定自然结束（用户明确告别可例外）。 */
    private int minTurns = 2;

    /** 判定结束所需的最低置信度（0–1）。 */
    private double confidenceThreshold = 0.8;

    /** 结束判定超时（秒）；超时/失败按不结束处理。 */
    private int judgeTimeoutSeconds = 15;

    /** 传给判定器的历史对话最大字符数。 */
    private int maxDialogueChars = 6000;
}
