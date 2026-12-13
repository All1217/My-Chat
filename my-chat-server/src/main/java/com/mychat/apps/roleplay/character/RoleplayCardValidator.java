package com.mychat.apps.roleplay.character;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 角色卡字段校验：必填、长度、模板占位符。 */
@Component
public class RoleplayCardValidator {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^}]+)}}");

    /** 校验并抛 IllegalArgumentException（Controller 转 400）。 */
    public void validate(RoleplayCardRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("角色卡不能为空");
        }
        require(request.name(), "角色名", 100);
        require(request.description(), "人设", 4000);
        require(request.firstMessage(), "开场白", 2000);
        optional(request.tagline(), "一句话简介", 200);
        optional(request.personality(), "性格", 1000);
        optional(request.scenario(), "初始场景", 1500);
        optional(request.exampleDialogue(), "示例对话", 4000);
        optional(request.systemPrompt(), "系统提示", 2000);
        List<String> tags = request.tags();
        if (tags != null && tags.size() > 10) {
            throw new IllegalArgumentException("标签最多 10 个");
        }
        if (tags != null) {
            for (String tag : tags) {
                optional(tag, "标签", 20);
            }
        }
        checkPlaceholders(request.description());
        checkPlaceholders(request.firstMessage());
        checkPlaceholders(request.exampleDialogue());
        checkPlaceholders(request.systemPrompt());
    }

    /** 必填字段与长度。 */
    private void require(String value, String label, int max) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        if (value.trim().length() > max) {
            throw new IllegalArgumentException(label + "不能超过 " + max + " 字");
        }
    }

    /** 可选字段长度。 */
    private void optional(String value, String label, int max) {
        if (StringUtils.hasText(value) && value.trim().length() > max) {
            throw new IllegalArgumentException(label + "不能超过 " + max + " 字");
        }
    }

    /** 只允许 {{char}} / {{user}} 两个占位符，避免未知注入面。 */
    private void checkPlaceholders(String value) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        Matcher matcher = PLACEHOLDER.matcher(value);
        while (matcher.find()) {
            String key = matcher.group(1).trim();
            if (!"char".equals(key) && !"user".equals(key)) {
                throw new IllegalArgumentException("不支持的占位符：{{" + key + "}}，仅支持 {{char}} / {{user}}");
            }
        }
    }
}
