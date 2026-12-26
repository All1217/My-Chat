package com.mychat.job;

import com.baomidou.mybatisplus.extension.service.IService;
import com.mychat.entity.po.AsyncJob;
import com.mychat.vo.AsyncJobHistoryPageVO;
import com.mychat.vo.AsyncJobVO;
import com.mychat.vo.TextExportVO;

import java.time.Duration;
import java.util.List;

public interface AsyncJobService extends IService<AsyncJob> {

    /**
     * 落库 PENDING 后立刻异步执行，HTTP 不等待 Handler。
     * 成功时默认弹窗+音效。
     */
    AsyncJobVO submit(String jobType, String title, String refId, String payload);

    /**
     * @param notifyOnSuccess {@code false} 时成功不弹窗不播声；失败始终提醒
     */
    AsyncJobVO submit(String jobType, String title, String refId, String payload, boolean notifyOnSuccess);

    List<AsyncJobVO> listActive();

    /**
     * 更新运行中任务的进度并推送 SSE（不改变状态）。
     * <p>仅 PENDING/RUNNING 生效；终态/不存在直接忽略；相同进度不重复推。</p>
     */
    void updateProgress(String jobId, Integer progress, String currentStep, String progressText);

    /** 最近任务（按创建时间倒序，最多 limit 条；limit 夹在 1–50）。 */
    List<AsyncJobVO> listRecent(int limit);

    /** 终态后台任务历史分页；status 仅支持 SUCCEEDED/FAILED，jobType/keyword 可选。 */
    AsyncJobHistoryPageVO listHistory(int page, int size, String status, String jobType, String keyword);

    /** 导出匹配筛选条件的全部历史任务（csv 或 txt）。 */
    TextExportVO exportHistory(String format, String status, String jobType, String keyword);

    /**
     * 启动时把长时间卡在 PENDING/RUNNING 的任务标 FAILED。
     *
     * @return 更新条数
     */
    int failStaleJobs(Duration olderThan);
}
