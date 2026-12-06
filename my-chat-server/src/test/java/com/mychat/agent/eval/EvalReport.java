package com.mychat.agent.eval;

import java.util.ArrayList;
import java.util.List;

/** 一次评测运行的聚合结果。 */
public final class EvalReport {

    private final List<EvalResult> rows = new ArrayList<>();

    /** 追加一条结果。 */
    public void add(EvalResult result) {
        rows.add(result);
    }

    /** 只读结果列表。 */
    public List<EvalResult> rows() {
        return List.copyOf(rows);
    }
}
