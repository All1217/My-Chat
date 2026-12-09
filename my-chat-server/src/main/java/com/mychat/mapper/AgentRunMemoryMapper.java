package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.AgentRunMemory;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** 运行工作记忆 Mapper；按 (run_id, kind, mem_key) 幂等 upsert。 */
@Mapper
public interface AgentRunMemoryMapper extends BaseMapper<AgentRunMemory> {

    /** 写入或覆盖一条记忆；幂等重放不会产生重复行。 */
    @Insert("""
            INSERT INTO agent_run_memory
                (id, run_id, kind, mem_key, step_index, status, text, detail,
                 original_chars, created_at, updated_at)
            VALUES
                (#{id}, #{runId}, #{kind}, #{memKey}, #{stepIndex}, #{status}, #{text},
                 #{detail, typeHandler=com.mychat.mapper.typehandler.JsonbMapTypeHandler},
                 #{originalChars}, #{createdAt}, #{updatedAt})
            ON CONFLICT (run_id, kind, mem_key) DO UPDATE SET
                step_index = EXCLUDED.step_index,
                status = EXCLUDED.status,
                text = EXCLUDED.text,
                detail = EXCLUDED.detail,
                original_chars = EXCLUDED.original_chars,
                updated_at = EXCLUDED.updated_at
            """)
    int upsert(AgentRunMemory memory);
}
