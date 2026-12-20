package com.mychat.apps.papertrade.ledger.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** paper_position 表访问。 */
@Mapper
public interface PaperPositionMapper extends BaseMapper<PaperPosition> {

    /** 行锁读取账户下某标的持仓。 */
    @Select("SELECT * FROM paper_position WHERE account_id = #{accountId} AND symbol = #{symbol} FOR UPDATE")
    PaperPosition selectByAccountAndSymbolForUpdate(
            @Param("accountId") String accountId, @Param("symbol") String symbol);
}
