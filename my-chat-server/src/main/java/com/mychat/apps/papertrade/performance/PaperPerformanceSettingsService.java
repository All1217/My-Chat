package com.mychat.apps.papertrade.performance;

import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.papertrade.performance.entity.dto.PaperPerformanceSettingsRequest;
import com.mychat.apps.papertrade.performance.entity.po.PaperPerformanceSettings;
import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformanceSettingsVO;
import com.mychat.apps.papertrade.performance.mapper.PaperPerformanceSettingsMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 业绩设置：基准代码、样本切线、无风险利率。 */
@Service
@RequiredArgsConstructor
public class PaperPerformanceSettingsService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaperPerformanceSettingsMapper mapper;

    /** 读取设置；不存在则补默认行。 */
    @Transactional
    public PaperPerformanceSettings requireSettings() {
        PaperPerformanceSettings row = mapper.selectById(PaperPerformanceSettings.DEFAULT_ID);
        if (row != null) {
            return row;
        }
        row = new PaperPerformanceSettings();
        row.setAccountId(PaperPerformanceSettings.DEFAULT_ID);
        row.setBenchmarkSymbol(PaperPerformanceSettings.DEFAULT_BENCHMARK);
        row.setRiskFreeRate(PaperPerformanceSettings.DEFAULT_RISK_FREE_RATE);
        row.setUpdatedAt(LocalDateTime.now());
        mapper.insert(row);
        return row;
    }

    /** 设置视图。 */
    public PaperPerformanceSettingsVO get() {
        return toVo(requireSettings());
    }

    /** 保存设置并校验。 */
    @Transactional
    public PaperPerformanceSettingsVO update(PaperPerformanceSettingsRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (!StringUtils.hasText(req.getBenchmarkSymbol())) {
            throw new IllegalArgumentException("基准代码不能为空");
        }
        String benchmark = req.getBenchmarkSymbol().trim().toUpperCase(Locale.ROOT);
        var resolved = MarketSymbolParser.parse(benchmark);
        if (!resolved.cn()) {
            throw new IllegalArgumentException("业绩基准暂只支持 A 股指数或 ETF 代码");
        }
        BigDecimal rf = req.getRiskFreeRate() == null
                ? PaperPerformanceSettings.DEFAULT_RISK_FREE_RATE : req.getRiskFreeRate();
        if (rf.compareTo(BigDecimal.ZERO) < 0 || rf.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("无风险利率须在 0–1 之间");
        }
        PaperPerformanceSettings row = requireSettings();
        row.setBenchmarkSymbol(benchmark);
        row.setSampleCutoffDate(req.getSampleCutoffDate());
        row.setRiskFreeRate(rf);
        row.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(row);
        return toVo(row);
    }

    private static PaperPerformanceSettingsVO toVo(PaperPerformanceSettings row) {
        PaperPerformanceSettingsVO vo = new PaperPerformanceSettingsVO();
        vo.setBenchmarkSymbol(row.getBenchmarkSymbol());
        vo.setSampleCutoffDate(row.getSampleCutoffDate() == null ? null : row.getSampleCutoffDate().toString());
        vo.setRiskFreeRate(row.getRiskFreeRate());
        if (row.getUpdatedAt() != null) {
            vo.setUpdatedAt(row.getUpdatedAt().format(TS));
        }
        return vo;
    }
}
