package com.mychat.apps.papertrade.ledger.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** paper_account 表访问。 */
@Mapper
public interface PaperAccountMapper extends BaseMapper<PaperAccount> {

    /** 行锁读取账户，串行化同一账户的下单与重置。 */
    @Select("SELECT * FROM paper_account WHERE id = #{id} FOR UPDATE")
    PaperAccount selectByIdForUpdate(@Param("id") String id);
}
