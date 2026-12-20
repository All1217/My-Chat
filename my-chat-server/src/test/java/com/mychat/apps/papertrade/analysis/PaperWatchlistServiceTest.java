package com.mychat.apps.papertrade.analysis;

import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.analysis.entity.po.PaperWatchlistItem;
import com.mychat.apps.papertrade.analysis.mapper.PaperWatchlistItemMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 自选股新增、去重、上限与删除。 */
class PaperWatchlistServiceTest {

    /** 新增会校验行情并保存名称。 */
    @Test
    void shouldAddSymbolWithQuoteName() {
        PaperWatchlistItemMapper mapper = mock(PaperWatchlistItemMapper.class);
        MarketQuoteClient quoteClient = mock(MarketQuoteClient.class);
        MarketQuoteVO quote = new MarketQuoteVO();
        quote.setName("贵州茅台");
        when(mapper.selectById("600519")).thenReturn(null);
        when(mapper.selectCount(null)).thenReturn(0L);
        when(quoteClient.fetch("600519", "1Y")).thenReturn(quote);
        when(mapper.selectList(any())).thenReturn(List.of());
        PaperWatchlistService service = new PaperWatchlistService(mapper, quoteClient);

        service.add("600519");

        verify(mapper).insert(any(PaperWatchlistItem.class));
    }

    /** 重复代码幂等返回，不重复写库。 */
    @Test
    void shouldKeepDuplicateIdempotent() {
        PaperWatchlistItemMapper mapper = mock(PaperWatchlistItemMapper.class);
        MarketQuoteClient quoteClient = mock(MarketQuoteClient.class);
        when(mapper.selectById("600519")).thenReturn(new PaperWatchlistItem());
        when(mapper.selectList(any())).thenReturn(List.of());
        PaperWatchlistService service = new PaperWatchlistService(mapper, quoteClient);

        service.add("600519");

        verify(mapper, never()).insert(any(PaperWatchlistItem.class));
        verify(quoteClient, never()).fetch(any(), any());
    }

    /** 超过 8 只时拒绝。 */
    @Test
    void shouldRejectWhenWatchlistFull() {
        PaperWatchlistItemMapper mapper = mock(PaperWatchlistItemMapper.class);
        MarketQuoteClient quoteClient = mock(MarketQuoteClient.class);
        when(mapper.selectById("600519")).thenReturn(null);
        when(mapper.selectCount(null)).thenReturn((long) PaperWatchlistService.MAX_SYMBOLS);
        PaperWatchlistService service = new PaperWatchlistService(mapper, quoteClient);

        assertThatThrownBy(() -> service.add("600519"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("最多");
    }

    /** 删除前规范化代码。 */
    @Test
    void shouldNormalizeBeforeDelete() {
        PaperWatchlistItemMapper mapper = mock(PaperWatchlistItemMapper.class);
        MarketQuoteClient quoteClient = mock(MarketQuoteClient.class);
        when(mapper.selectList(any())).thenReturn(List.of());
        PaperWatchlistService service = new PaperWatchlistService(mapper, quoteClient);

        assertThat(service.remove(" 600519 ")).isEmpty();

        verify(mapper).deleteById("600519");
    }
}
