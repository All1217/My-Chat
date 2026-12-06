package com.mychat.apps.market;

import com.mychat.apps.market.datasource.MarketDataSourceKeys;
import com.mychat.apps.market.datasource.MarketDataSourceService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** ETF 溢价源停用后查询应 fail-closed。 */
class EtfPremiumClientDisabledTest {

    /** 停用时 lookup 直接返回 null，不发起网络请求。 */
    @Test
    void shouldReturnNullWhenPremiumSourceDisabled() {
        MarketDataSourceService settings = mock(MarketDataSourceService.class);
        when(settings.isEnabled(MarketDataSourceKeys.ETF_PREMIUM_EASTMONEY)).thenReturn(false);
        EtfPremiumClient client = new EtfPremiumClient();
        client.setDataSourceService(settings);

        assertThat(client.newSession().lookup("510300")).isNull();
    }
}
