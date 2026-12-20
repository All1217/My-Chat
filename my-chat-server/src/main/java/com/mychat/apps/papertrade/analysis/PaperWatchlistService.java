package com.mychat.apps.papertrade.analysis;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistItem;
import com.mychat.apps.papertrade.analysis.entity.vo.PaperWatchlistItemVO;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** 模拟炒股“股市分析”自选股读写与代码校验。 */
@Service
@RequiredArgsConstructor
public class PaperWatchlistService {

    public static final int MAX_SYMBOLS = 10;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaperWatchlistItemMapper mapper;
    private final MarketQuoteClient quoteClient;

    /** 按加入时间列出全部自选。 */
    public List<PaperWatchlistItemVO> list() {
        return toVoList(mapper.selectList(new LambdaQueryWrapper<PaperWatchlistItem>()
                .orderByAsc(PaperWatchlistItem::getCreatedAt)
                .orderByAsc(PaperWatchlistItem::getSymbol)));
    }

    /** 实体列表，供定时分析遍历。 */
    public List<PaperWatchlistItem> listEntities() {
        return mapper.selectList(new LambdaQueryWrapper<PaperWatchlistItem>()
                .orderByAsc(PaperWatchlistItem::getCreatedAt)
                .orderByAsc(PaperWatchlistItem::getSymbol));
    }

    /**
     * 新增自选：规范化代码、校验行情、保存名称；重复代码幂等，超过上限拒绝。
     */
    @Transactional
    public List<PaperWatchlistItemVO> add(String rawSymbol) {
        if (!StringUtils.hasText(rawSymbol)) {
            throw new IllegalArgumentException("请输入股票代码");
        }
        ResolvedSymbol resolved = MarketSymbolParser.parse(rawSymbol.trim());
        String symbol = resolved.symbol();
        PaperWatchlistItem existing = mapper.selectById(symbol);
        if (existing != null) {
            return list();
        }
        Long count = mapper.selectCount(null);
        if (count != null && count >= MAX_SYMBOLS) {
            throw new IllegalArgumentException("自选股最多 " + MAX_SYMBOLS + " 只，请先删除后再添加");
        }
        // 拉一次行情确认代码可用，并保存展示名称；历史不足仍允许加入，分析时会提示数据不足
        MarketQuoteVO quote;
        try {
            quote = quoteClient.fetch(symbol, "1Y");
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("无法取得该代码行情：" + symbol);
        }
        PaperWatchlistItem item = new PaperWatchlistItem();
        item.setSymbol(symbol);
        item.setName(StringUtils.hasText(quote.getName()) ? quote.getName().trim() : symbol);
        item.setCreatedAt(LocalDateTime.now());
        mapper.insert(item);
        return list();
    }

    /** 删除自选；不存在时保持幂等。 */
    @Transactional
    public List<PaperWatchlistItemVO> remove(String rawSymbol) {
        if (!StringUtils.hasText(rawSymbol)) {
            throw new IllegalArgumentException("股票代码不能为空");
        }
        String symbol = MarketSymbolParser.parse(rawSymbol.trim()).symbol();
        mapper.deleteById(symbol);
        return list();
    }

    /** 实体转视图，时间按统一格式输出。 */
    private static List<PaperWatchlistItemVO> toVoList(List<PaperWatchlistItem> rows) {
        List<PaperWatchlistItemVO> out = new ArrayList<>();
        for (PaperWatchlistItem row : rows) {
            PaperWatchlistItemVO vo = new PaperWatchlistItemVO();
            vo.setSymbol(row.getSymbol());
            vo.setName(row.getName());
            if (row.getCreatedAt() != null) {
                vo.setCreatedAt(row.getCreatedAt().format(TS));
            }
            out.add(vo);
        }
        return out;
    }
}
