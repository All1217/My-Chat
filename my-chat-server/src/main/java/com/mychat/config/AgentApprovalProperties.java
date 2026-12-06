package com.mychat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/** Agent 审批配置：哪些工具组命中后必须在执行前等待人工批准。 */
@Data
@Component
@ConfigurationProperties(prefix = "agent.approval")
public class AgentApprovalProperties {

    /** 需要进入审批的工具组 id（对应 ToolCatalog 的登记 id）；默认空表示不拦截。 */
    private List<String> askTools = List.of();

    /** 审批有效期（小时）；过期后即使批准也不再放行。 */
    private int expiresHours = 24;
}
