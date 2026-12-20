package com.mychat.apps.papertrade.replay.entity.vo;

import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformancePointVO;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 回放参数组详情：曲线 + 成交。 */
@Data
public class PaperReplayVariantDetailVO {
    private PaperReplayVariantVO variant;
    private List<PaperPerformancePointVO> series = new ArrayList<>();
    private List<PaperReplayFillVO> fills = new ArrayList<>();
}
