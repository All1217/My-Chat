package com.mychat.service.agent;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import lombok.extern.slf4j.Slf4j;

import java.util.UUID;

/**
 * 主聊天上传附件正文存档：本轮正文进 prompt，后续追问按会话取最近一份补充进上下文。
 * <p>只存抽取后的纯文本；文件名与大小仍由 Session Memory 的短消息展示。</p>
 */
@Slf4j
@Service
public class ChatUploadStore {

    private final JdbcTemplate jdbcTemplate;

    /** 注入 JDBC 模板。 */
    public ChatUploadStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 保存一份已抽取正文；失败只告警，不影响本轮聊天。 */
    public void save(String chatId, String filename, String content) {
        if (chatId == null || chatId.isBlank() || content == null || content.isBlank()) {
            return;
        }
        try {
            jdbcTemplate.update(
                    "insert into chat_upload_attachment (id, conversation_id, filename, content, created_at)"
                            + " values (?, ?, ?, ?, now())",
                    UUID.randomUUID().toString(), chatId, filename, content);
        } catch (RuntimeException exception) {
            // 存档失败不应中断回答
            log.warn("保存上传附件失败 chatId={}: {}", chatId, exception.getMessage());
        }
    }

    /** 取会话最近一份附件正文；没有返回 null。 */
    public String latestContent(String chatId) {
        if (chatId == null || chatId.isBlank()) {
            return null;
        }
        try {
            var rows = jdbcTemplate.queryForList(
                    "select content from chat_upload_attachment"
                            + " where conversation_id = ? order by created_at desc limit 1",
                    String.class, chatId);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
