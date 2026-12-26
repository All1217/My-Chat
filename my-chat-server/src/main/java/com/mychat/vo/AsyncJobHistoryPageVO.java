package com.mychat.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** 后台任务历史分页结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AsyncJobHistoryPageVO {

    /** 当前页记录。 */
    private List<AsyncJobVO> records = new ArrayList<>();

    /** 匹配筛选条件的总记录数。 */
    private long total;

    /** 当前页码（从 1 开始）。 */
    private int page;

    /** 每页大小。 */
    private int size;

    /** 历史任务类型去重列表，供筛选项使用。 */
    private List<String> jobTypes = new ArrayList<>();
}
