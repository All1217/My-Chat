package com.mychat.apps.market;

import com.mychat.apps.market.datasource.MarketDataSourceService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 行情客户端读取全局数据源顺序；未注入配置时保持默认顺序。 */
class MarketQuoteClientSourceOrderTest {

    /** 配置服务返回的顺序应直接生效。 */
    @Test
    void shouldUseConfiguredSourceOrder() {
        MarketDataSourceService settings = mock(MarketDataSourceService.class);
        when(settings.orderedQuoteKeys()).thenReturn(List.of("TENCENT", "SINA"));
        MarketQuoteClient client = new MarketQuoteClient();
        client.setDataSourceService(settings);

        assertThat(client.quoteOrder()).containsExactly("TENCENT", "SINA");
    }

    /** 测试环境未注入配置时保持原先东财→腾讯→新浪。 */
    @Test
    void shouldUseDefaultOrderWithoutSettings() {
        MarketQuoteClient client = new MarketQuoteClient();

        assertThat(client.quoteOrder()).containsExactly("EASTMONEY", "TENCENT", "SINA");
    }
}
