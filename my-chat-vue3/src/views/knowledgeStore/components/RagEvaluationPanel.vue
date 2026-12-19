<template>
  <div class="eval-panel">
    <div class="eval-head">
      <div>
        <h2>评估看板</h2>
        <p class="eval-hint">
          离线检索评估：按当前知识库的评估用例运行向量检索，统计 Recall@K / Precision@K / MRR / NDCG@K。
        </p>
      </div>
      <div class="run-controls">
        <span class="control-label">topK</span>
        <el-input-number v-model="runTopK" :min="1" :max="20" size="small" />
        <span class="control-label">相似度阈值</span>
        <el-input-number v-model="runThreshold" :min="0" :max="1" :step="0.05" :precision="2"
          size="small" />
        <span class="control-label">查询优化</span>
        <el-select v-model="runQueryMode" size="small" style="width: 130px">
          <el-option label="关闭" value="off" />
          <el-option label="Query 改写" value="rewrite" />
          <el-option label="Multi-Query" value="multi_query" />
        </el-select>
        <template v-if="runQueryMode === 'multi_query'">
          <span class="control-label">变体数</span>
          <el-input-number v-model="runMultiQueryCount" :min="1" :max="5" size="small" />
        </template>
        <span class="control-label">混合检索</span>
        <el-switch v-model="runHybridEnabled" size="small" />
        <el-button v-if="runHybridEnabled" link type="primary" size="small"
          @click="runShowHybridParams = !runShowHybridParams">
          {{ runShowHybridParams ? '收起混合参数' : '混合参数' }}
        </el-button>
        <span class="rerank-inline">
          <span class="control-label">精排</span>
          <el-switch v-model="runRerankEnabled" size="small" />
          <template v-if="runRerankEnabled">
            <span class="control-label">候选池</span>
            <el-input-number v-model="runRerankCandidateTopK" :min="1" :max="50" size="small" />
            <span class="control-label">阈值</span>
            <el-input-number v-model="runRerankScoreThreshold" :min="0" :max="1" :step="0.05"
              :precision="2" size="small" />
          </template>
        </span>
        <el-button type="primary" :loading="starting" :disabled="isRunning || cases.length === 0"
          @click="startRun">
          运行评估
        </el-button>
      </div>
    </div>

    <div v-if="runHybridEnabled && runShowHybridParams" class="hybrid-params">
      <span class="control-label">融合方式</span>
      <el-select v-model="runHybridFusion" size="small" style="width: 140px">
        <el-option label="加权 RRF" value="weighted_rrf" />
        <el-option label="标准 RRF" value="rrf" />
      </el-select>
      <span class="control-label">向量权重</span>
      <el-input-number v-model="runHybridVectorWeight" :min="0" :max="1" :step="0.05"
        :precision="2" size="small" />
      <span class="control-label">关键词权重</span>
      <el-input-number v-model="runHybridKeywordWeight" :min="0" :max="1" :step="0.05"
        :precision="2" size="small" />
      <span class="control-label">RRF k</span>
      <el-input-number v-model="runHybridRrfK" :min="1" :max="100" size="small" />
      <span class="control-label">向量候选</span>
      <el-input-number v-model="runHybridVectorTopK" :min="1" :max="50" size="small" />
      <span class="control-label">关键词候选</span>
      <el-input-number v-model="runHybridKeywordTopK" :min="1" :max="50" size="small" />
      <span class="control-label">最低匹配</span>
      <el-input-number v-model="runHybridKeywordMinMatch" :min="0" :max="1" :step="0.05"
        :precision="2" size="small" />
    </div>

    <el-alert v-if="activeRun" type="warning" :closable="false" show-icon class="run-alert"
      :title="activeRun.status === 'PENDING' ? '评估任务已提交，等待执行…' : '评估运行中，完成后自动刷新结果…'" />

    <div class="metric-grid">
      <div class="metric-card">
        <div class="metric-label">Recall@K</div>
        <div class="metric-value">{{ formatMetric(displayRun?.recallAtK) }}</div>
        <div class="metric-sub">平均召回率</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">Precision@K</div>
        <div class="metric-value">{{ formatMetric(displayRun?.precisionAtK) }}</div>
        <div class="metric-sub">平均精准率</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">MRR</div>
        <div class="metric-value">{{ formatMetric(displayRun?.mrr) }}</div>
        <div class="metric-sub">首个相关命中排名</div>
      </div>
      <div class="metric-card">
        <div class="metric-label">NDCG@K</div>
        <div class="metric-value">{{ formatMetric(displayRun?.ndcgAtK) }}</div>
        <div class="metric-sub">{{ displayRun ? `K=${displayRun.topK} · 阈值 ${displayRun.similarityThreshold}` : '排序质量' }}</div>
      </div>
    </div>

    <div v-if="compareResult" class="compare-panel">
      <div class="section-head">
        <h3>运行对比：{{ runLabel(compareResult.base) }}（基准） → {{ runLabel(compareResult.target) }}（目标）</h3>
        <el-button link type="primary" size="small" @click="compareResult = null">收起</el-button>
      </div>
      <div class="compare-grid">
        <div v-for="item in compareItems" :key="item.key" class="compare-card">
          <div class="metric-label">{{ item.label }}</div>
          <div class="compare-values">
            <span>{{ formatMetric(item.value?.base) }}</span>
            <span class="arrow">→</span>
            <span>{{ formatMetric(item.value?.target) }}</span>
          </div>
          <div class="compare-delta" :class="deltaClass(item.value?.delta)">
            {{ formatDelta(item.value?.delta) }}
          </div>
        </div>
      </div>
    </div>

    <section class="eval-section">
      <div class="section-head">
        <h3>评估集（Golden Set） <span class="section-count">{{ cases.length }} 条</span></h3>
        <div class="section-actions">
          <el-button size="small" type="primary" :icon="Plus" @click="openCreateCase">新增用例</el-button>
          <el-button size="small" :icon="Upload" :loading="importing" @click="triggerImport">导入 JSON</el-button>
          <el-button size="small" :icon="Download" :loading="exporting" :disabled="cases.length === 0"
            @click="exportCases">导出 JSON</el-button>
          <input ref="importInputRef" type="file" accept=".json,application/json" class="hidden-input"
            @change="handleImportFile" />
        </div>
      </div>
      <el-table :data="cases" v-loading="casesLoading" stripe size="small"
        empty-text="暂无评估用例，点击“新增用例”或导入 JSON" style="width: 100%">
        <el-table-column prop="query" label="问题" min-width="220" show-overflow-tooltip />
        <el-table-column prop="groundTruthAnswer" label="标准答案" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.groundTruthAnswer || '—' }}</template>
        </el-table-column>
        <el-table-column label="期望命中 chunk" min-width="240">
          <template #default="{ row }">
            <div class="chunk-tags">
              <el-tag v-for="chunk in row.expectedChunks" :key="chunk.chunkId" size="small" type="info">
                {{ chunk.filename || chunk.documentId || chunk.chunkId }} #{{ (chunk.position ?? 0) + 1 }}
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="165">
          <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openEditCase(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="deleteCaseRow(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="eval-section">
      <div class="section-head">
        <h3>运行历史与对比 <span class="section-count">{{ runs.length }} 条</span></h3>
        <div class="section-actions">
          <span v-if="compareSelection.length > 0" class="compare-tip">已选 {{ compareSelection.length }} / 2 次运行</span>
          <el-button size="small" type="primary" :loading="comparing"
            :disabled="compareSelection.length !== 2" @click="compareRunsNow">对比选中运行</el-button>
          <el-button size="small" :icon="Refresh" :loading="runsLoading" @click="loadRuns().then(syncPolling)">刷新</el-button>
        </div>
      </div>
      <el-table :data="runs" v-loading="runsLoading" stripe size="small"
        empty-text="暂无评估运行" style="width: 100%">
        <el-table-column label="对比" width="60" align="center">
          <template #default="{ row }">
            <el-button link size="small" :type="compareSelection.includes(row.id) ? 'primary' : 'info'"
              :disabled="row.status !== 'SUCCEEDED'" @click="toggleCompare(row)">
              {{ compareSelection.includes(row.id) ? '已选' : '选择' }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="时间" width="150">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="参数" width="170">
          <template #default="{ row }">
            <div>topK {{ row.topK }} / 阈值 {{ row.similarityThreshold }}</div>
            <div class="param-mode">
              {{ queryModeLabel(row.queryMode) }}
              <span v-if="row.queryMode === 'multi_query'"> · 变体 {{ row.multiQueryCount ?? 3 }}</span>
            </div>
            <div class="param-mode">{{ hybridSummary(row) }}</div>
            <div v-if="(row.queryFallbackCount ?? 0) > 0" class="param-fallback">
              改写回退 {{ row.queryFallbackCount }} 题
            </div>
            <div v-if="(row.keywordFallbackCount ?? 0) > 0" class="param-fallback">
              关键词回退 {{ row.keywordFallbackCount }} 题
            </div>
            <div class="param-mode">{{ rerankSummary(row) }}</div>
            <div v-if="(row.rerankFallbackCount ?? 0) > 0" class="param-fallback">
              精排回退 {{ row.rerankFallbackCount }} 题
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="caseCount" label="用例数" width="68" />
        <el-table-column label="Recall@K" width="86">
          <template #default="{ row }">{{ formatMetric(row.recallAtK) }}</template>
        </el-table-column>
        <el-table-column label="Precision@K" width="92">
          <template #default="{ row }">{{ formatMetric(row.precisionAtK) }}</template>
        </el-table-column>
        <el-table-column label="MRR" width="72">
          <template #default="{ row }">{{ formatMetric(row.mrr) }}</template>
        </el-table-column>
        <el-table-column label="NDCG@K" width="82">
          <template #default="{ row }">{{ formatMetric(row.ndcgAtK) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openRunDetail(row.id)">查看详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="caseDialogOpen" :title="editingCaseId ? '编辑评估用例' : '新增评估用例'" width="820px"
      destroy-on-close>
      <el-form label-width="96px">
        <el-form-item label="问题" required>
          <el-input v-model="caseQuery" type="textarea" :rows="3" maxlength="1000" show-word-limit
            placeholder="输入需要评估的问题，例如：Java 三大特性是什么？" />
        </el-form-item>
        <el-form-item label="标准答案">
          <el-input v-model="caseAnswer" type="textarea" :rows="2" placeholder="可选，供后续生成侧评估使用" />
        </el-form-item>
        <el-form-item label="期望 chunk" required>
          <div class="chunk-picker">
            <div class="chunk-picker-bar">
              <span class="control-label">选择文档</span>
              <el-select v-model="selectedDocId" placeholder="选择文档加载分段" size="small"
                :loading="docsLoading" style="width: 280px" @change="handleDocChange">
                <el-option v-for="doc in docList" :key="doc.id" :label="doc.filename"
                  :value="doc.id" :disabled="doc.status !== 'READY'" />
              </el-select>
              <span class="chunk-picker-tip">已选 {{ selectedChunks.length }} 个；切换文档不会清空已选</span>
            </div>
            <div class="selected-chunks" v-if="selectedChunks.length > 0">
              <el-tag v-for="chunk in selectedChunks" :key="chunk.chunkId" closable size="small"
                @close="removeSelectedChunk(chunk.chunkId)">
                {{ chunk.filename || chunk.documentId || chunk.chunkId }} #{{ (chunk.position ?? 0) + 1 }}
              </el-tag>
            </div>
            <div v-loading="docChunksLoading" class="chunk-list">
              <div v-if="selectedDocId && docChunks.length === 0 && !docChunksLoading" class="empty-tip">
                该文档暂无分段，请先确认已向量化
              </div>
              <div v-for="chunk in docChunks" :key="chunk.chunkId" class="chunk-item">
                <input type="checkbox" :checked="isChunkSelected(chunk.chunkId)"
                  @change="onChunkCheck(chunk, $event)" />
                <div class="chunk-item-body">
                  <div class="chunk-item-title">
                    <strong>#{{ chunk.position + 1 }}</strong>
                    <span>{{ currentDocName }}</span>
                  </div>
                  <div v-if="chunk.summary" class="chunk-item-summary">摘要：{{ chunk.summary }}</div>
                  <div class="chunk-item-text">{{ chunk.content }}</div>
                </div>
              </div>
            </div>
            <div v-if="docList.length === 0 && !docsLoading" class="empty-tip">
              当前知识库暂无文档，请先上传并向量化文档。
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="caseDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="savingCase" @click="saveCase">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailDrawerOpen" title="评估运行详情" size="760px" destroy-on-close
      @closed="handleDetailClosed">
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="currentRun">
          <div class="detail-head">
            <el-tag :type="statusType(currentRun.run.status)">{{ currentRun.run.status }}</el-tag>
            <span class="detail-id">运行 {{ currentRun.run.id.slice(0, 8) }}
              <template v-if="currentRun.run.jobId"> · 任务 {{ currentRun.run.jobId.slice(0, 8) }}</template>
            </span>
          </div>
          <el-alert v-if="currentRun.run.errorMessage" type="error" :closable="false"
            :title="currentRun.run.errorMessage" class="run-alert" />
          <div class="snapshot-box">
            <div><span>知识库</span>{{ currentRun.configSnapshot.kbName ?? currentRun.run.kbId }}</div>
            <div><span>参数</span>topK {{ currentRun.run.topK }} / 阈值 {{ currentRun.run.similarityThreshold }}</div>
            <div><span>查询优化</span>{{ queryModeLabel(currentRun.run.queryMode) }}
              <template v-if="currentRun.run.queryMode === 'multi_query'">
                · 变体数 {{ currentRun.run.multiQueryCount ?? 3 }}
              </template>
              <el-tag v-if="(currentRun.run.queryFallbackCount ?? 0) > 0" type="warning" size="small"
                class="fallback-tag">改写回退 {{ currentRun.run.queryFallbackCount }} 题</el-tag>
              <el-tag v-if="(currentRun.run.keywordFallbackCount ?? 0) > 0" type="warning" size="small"
                class="fallback-tag">关键词回退 {{ currentRun.run.keywordFallbackCount }} 题</el-tag>
            </div>
            <div><span>混合检索</span>{{ hybridSummary(currentRun.run) }}
              <template v-if="currentRun.run.hybridEnabled">
                · k={{ currentRun.run.hybridRrfK ?? 60 }}
                · 候选 {{ currentRun.run.hybridVectorTopK ?? 10 }}/{{ currentRun.run.hybridKeywordTopK ?? 10 }}
                · 最低匹配 {{ currentRun.run.hybridKeywordMinMatch ?? 0.2 }}
              </template>
            </div>
            <div><span>精排（Rerank）</span>{{ rerankSummary(currentRun.run) }}
              <template v-if="currentRun.run.rerankEnabled">
                · 模型 {{ currentRun.run.rerankModel || 'qwen3-rerank' }}
                · 阈值 {{ currentRun.run.rerankScoreThreshold ?? 0 }}
              </template>
              <el-tag v-if="(currentRun.run.rerankFallbackCount ?? 0) > 0" type="warning" size="small"
                class="fallback-tag">精排回退 {{ currentRun.run.rerankFallbackCount }} 题</el-tag>
            </div>
            <div><span>策略</span>{{ currentRun.run.strategyId || 'vector' }} · scope={{ currentRun.configSnapshot.scope || 'vector' }}</div>
            <div><span>指标版本</span>{{ currentRun.run.metricVersion || 'rag-eval-v1' }} · 用例 {{ currentRun.run.caseCount }}</div>
          </div>
          <div class="metric-grid compact">
            <div class="metric-card"><div class="metric-label">Recall@K</div><div class="metric-value">{{ formatMetric(currentRun.run.recallAtK) }}</div></div>
            <div class="metric-card"><div class="metric-label">Precision@K</div><div class="metric-value">{{ formatMetric(currentRun.run.precisionAtK) }}</div></div>
            <div class="metric-card"><div class="metric-label">MRR</div><div class="metric-value">{{ formatMetric(currentRun.run.mrr) }}</div></div>
            <div class="metric-card"><div class="metric-label">NDCG@K</div><div class="metric-value">{{ formatMetric(currentRun.run.ndcgAtK) }}</div></div>
          </div>
          <h3 class="detail-subtitle">单题结果</h3>
          <el-table :data="currentRun.results" stripe size="small" empty-text="暂无单题结果" style="width: 100%">
            <el-table-column type="expand">
              <template #default="{ row }">
                <div class="result-expand">
                  <div class="expected-row">
                    <span class="control-label">期望 chunk：</span>
                    <el-tag v-for="chunk in row.expectedChunks" :key="chunk.chunkId" size="small"
                      :type="row.matchedChunkIds.includes(chunk.chunkId) ? 'success' : 'danger'">
                      {{ chunk.filename || chunk.documentId || chunk.chunkId }} #{{ (chunk.position ?? 0) + 1 }}
                      {{ row.matchedChunkIds.includes(chunk.chunkId) ? '（命中）' : '（遗漏）' }}
                    </el-tag>
                  </div>
                  <div class="expected-row">
                    <span class="control-label">实际检索查询：</span>
                    <el-tag v-if="row.rewriteFallback" size="small" type="warning">改写失败已回退</el-tag>
                    <el-tag v-if="row.keywordFallback" size="small" type="warning">关键词失败已回退</el-tag>
                    <el-tag v-if="row.rerankFallback" size="small" type="warning">精排失败已回退</el-tag>
                    <el-tag v-for="(q, qIdx) in (row.effectiveQueries ?? [])" :key="qIdx" size="small" type="info">
                      {{ q }}
                    </el-tag>
                  </div>
                  <div v-if="row.hits.length === 0" class="empty-tip">无命中片段</div>
                  <div v-for="(hit, idx) in row.hits" :key="hit.chunkId || idx" class="hit-card">
                    <div class="hit-head">
                      <el-tag size="small">#{{ hit.rank ?? idx + 1 }}</el-tag>
                      <el-tag v-for="src in (hit.retrievalSources ?? [])" :key="src" size="small"
                        :type="src === 'keyword' ? 'warning' : 'info'">
                        {{ channelLabel(src) }}
                      </el-tag>
                      <span class="hit-file">{{ hit.filename || hit.documentId || '未知文件' }}</span>
                      <span class="hit-score">score {{ formatMetric(hit.score) }}</span>
                      <span v-if="hit.vectorScore != null" class="hit-score">向量 {{ formatMetric(hit.vectorScore) }}</span>
                      <span v-if="hit.keywordScore != null" class="hit-score">关键词 {{ formatMetric(hit.keywordScore) }}</span>
                      <span v-if="hit.fusionScore != null" class="hit-score">融合 {{ formatMetric(hit.fusionScore) }}</span>
                      <span v-if="hit.rerankScore != null" class="hit-score">精排 {{ formatMetric(hit.rerankScore) }}</span>
                      <el-button v-if="(hit.text || '').length > 120" link type="primary" size="small"
                        @click="toggleResultHit(row.id, idx)">
                        {{ isResultHitExpanded(row.id, idx) ? '收起' : '展开' }}
                      </el-button>
                    </div>
                    <div class="hit-chunk-id">chunkId: {{ hit.chunkId || '—' }}</div>
                    <p class="hit-text" :class="{ expanded: isResultHitExpanded(row.id, idx) }">{{ hit.text || '—' }}</p>
                    <div v-if="hit.summary" class="hit-summary">摘要：{{ hit.summary }}</div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="sequenceNo" label="#" width="52">
              <template #default="{ row }">{{ row.sequenceNo + 1 }}</template>
            </el-table-column>
            <el-table-column prop="query" label="问题" min-width="180" show-overflow-tooltip />
            <el-table-column prop="hitCount" label="命中数" width="72" />
            <el-table-column label="Recall" width="82">
              <template #default="{ row }">{{ formatMetric(row.recallAtK) }}</template>
            </el-table-column>
            <el-table-column label="Precision" width="88">
              <template #default="{ row }">{{ formatMetric(row.precisionAtK) }}</template>
            </el-table-column>
            <el-table-column label="MRR" width="76">
              <template #default="{ row }">{{ formatMetric(row.reciprocalRank) }}</template>
            </el-table-column>
            <el-table-column label="NDCG" width="82">
              <template #default="{ row }">{{ formatMetric(row.ndcgAtK) }}</template>
            </el-table-column>
            <el-table-column label="命中/遗漏" width="92">
              <template #default="{ row }">{{ row.matchedChunkIds.length }} / {{ row.missedChunkIds.length }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Download, Plus, Refresh, Upload } from '@element-plus/icons-vue'
import { knowledgeApi } from '@/api/knowledge'
import { knowledgeEvalApi } from '@/api/knowledgeEval'
import { useNotifyStore } from '@/stores/notify'
import type { DocumentChunkItem, DocumentMeta, KnowledgeBase } from '@/types/knowledgeStore/types'
import type {
  RagEvalCase,
  RagEvalCaseExport,
  RagEvalExpectedChunk,
  RagEvalRunCompare,
  RagEvalRunDetail,
  RagEvalRunSummary,
} from '@/types/knowledgeStore/evaluation'
import type { AsyncJob } from '@/types/jobs'

const props = defineProps<{ kb: KnowledgeBase }>()
const notifyStore = useNotifyStore()

const cases = ref<RagEvalCase[]>([])
const casesLoading = ref(false)
const runs = ref<RagEvalRunSummary[]>([])
const runsLoading = ref(false)
const runTopK = ref(5)
const runThreshold = ref(0.5)
const runQueryMode = ref('rewrite')
const runMultiQueryCount = ref(3)
const runHybridEnabled = ref(true)
const runHybridFusion = ref('weighted_rrf')
const runHybridVectorWeight = ref(0.5)
const runHybridKeywordWeight = ref(0.5)
const runHybridRrfK = ref(60)
const runHybridVectorTopK = ref(10)
const runHybridKeywordTopK = ref(10)
const runHybridKeywordMinMatch = ref(0.2)
const runShowHybridParams = ref(false)
const runRerankEnabled = ref(false)
const runRerankCandidateTopK = ref(20)
const runRerankScoreThreshold = ref(0)
const starting = ref(false)
const exporting = ref(false)
const importing = ref(false)
const compareSelection = ref<string[]>([])
const compareResult = ref<RagEvalRunCompare | null>(null)
const comparing = ref(false)

const caseDialogOpen = ref(false)
const editingCaseId = ref('')
const caseQuery = ref('')
const caseAnswer = ref('')
const selectedChunks = ref<RagEvalExpectedChunk[]>([])
const savingCase = ref(false)
const docList = ref<DocumentMeta[]>([])
const docsLoading = ref(false)
const selectedDocId = ref('')
const docChunks = ref<DocumentChunkItem[]>([])
const docChunksLoading = ref(false)
const chunkCache = ref<Record<string, DocumentChunkItem[]>>({})
const importInputRef = ref<HTMLInputElement | null>(null)

const detailDrawerOpen = ref(false)
const detailLoading = ref(false)
const currentRun = ref<RagEvalRunDetail | null>(null)
const viewingRunId = ref('')
const expandedResultHits = ref<Record<string, boolean>>({})

let pollTimer: ReturnType<typeof setInterval> | undefined
let unsubscribeJob: (() => void) | undefined
let disposed = false

const activeRun = computed(() => runs.value.find((run) => isActiveStatus(run.status)) ?? null)
const isRunning = computed(() => activeRun.value !== null)
const displayRun = computed(() => {
  if (currentRun.value) return currentRun.value.run
  return runs.value.find((run) => run.status === 'SUCCEEDED') ?? runs.value[0] ?? null
})
const currentDocName = computed(
  () => docList.value.find((doc) => doc.id === selectedDocId.value)?.filename ?? '',
)
const compareItems = computed(() => [
  { key: 'recall', label: 'Recall@K', value: compareResult.value?.recallAtK },
  { key: 'precision', label: 'Precision@K', value: compareResult.value?.precisionAtK },
  { key: 'mrr', label: 'MRR', value: compareResult.value?.mrr },
  { key: 'ndcg', label: 'NDCG@K', value: compareResult.value?.ndcgAtK },
])

/** 是否处于进行中状态。 */
function isActiveStatus(status: string) {
  return status === 'PENDING' || status === 'RUNNING'
}

/** 状态标签类型。 */
function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCEEDED') return 'success'
  if (status === 'FAILED') return 'danger'
  if (status === 'RUNNING') return 'warning'
  return 'info'
}

/** 指标显示：空值显示短横线。 */
function formatMetric(value: number | null | undefined) {
  if (value == null || Number.isNaN(value)) return '—'
  return value.toFixed(4)
}

/** 对比差值显示：带正负号。 */
function formatDelta(value: number | null | undefined) {
  if (value == null || Number.isNaN(value)) return '—'
  const prefix = value > 0 ? '+' : ''
  return `${prefix}${value.toFixed(4)}`
}

/** 对比差值颜色。 */
function deltaClass(value: number | null | undefined) {
  if (value == null || value === 0) return 'neutral'
  return value > 0 ? 'positive' : 'negative'
}

/** 时间显示。 */
function formatTime(value: string | null | undefined) {
  return value || '—'
}

/** 运行对比标题：用时间/参数标识运行，避免只有不可辨认的短 ID。 */
function runLabel(run: RagEvalRunSummary) {
  const mode = queryModeLabel(run.queryMode)
  const count = run.queryMode === 'multi_query' ? `(${run.multiQueryCount ?? 3})` : ''
  const fallback = (run.queryFallbackCount ?? 0) > 0 ? ` · 回退 ${run.queryFallbackCount}` : ''
  const keywordFallback = (run.keywordFallbackCount ?? 0) > 0
    ? ` · 关键词回退 ${run.keywordFallbackCount}` : ''
  const rerank = (run.rerankFallbackCount ?? 0) > 0 ? ` · 精排回退 ${run.rerankFallbackCount}` : ''
  return `${formatTime(run.createdAt)} · topK ${run.topK} / 阈值 ${run.similarityThreshold} · ${mode}${count} · ${hybridSummary(run)} · ${rerankSummary(run)}${fallback}${keywordFallback}${rerank}`
}

/** 精排配置摘要。 */
function rerankSummary(run: RagEvalRunSummary) {
  if (!run.rerankEnabled) return '无精排'
  return `Rerank(候选 ${run.rerankCandidateTopK ?? 20}/阈值 ${run.rerankScoreThreshold ?? 0})`
}

/** 混合检索配置摘要。 */
function hybridSummary(run: RagEvalRunSummary) {
  if (!run.hybridEnabled) return '纯向量'
  const fusion = run.hybridFusion === 'rrf' ? '标准 RRF' : '加权 RRF'
  const vectorWeight = run.hybridVectorWeight ?? 0.5
  const keywordWeight = run.hybridKeywordWeight ?? 0.5
  return `混合(${fusion} ${vectorWeight}/${keywordWeight})`
}

/** 检索通道标签。 */
function channelLabel(value: string) {
  if (value === 'vector') return '向量'
  if (value === 'keyword') return '关键词'
  return value
}

/** 查询优化模式中文标签。 */
function queryModeLabel(mode: string | null | undefined) {
  if (mode === 'multi_query') return 'Multi-Query'
  if (mode === 'rewrite') return 'Query 改写'
  return '关闭'
}

/** 重置评估面板状态（切换知识库时）。 */
function resetPanel() {
  stopPolling()
  cases.value = []
  runs.value = []
  compareSelection.value = []
  compareResult.value = null
  currentRun.value = null
  viewingRunId.value = ''
  detailDrawerOpen.value = false
  caseDialogOpen.value = false
  syncRunDefaults()
}

/** 将知识库设置同步为评估运行默认值（保存设置后也会刷新，避免旧默认覆盖新配置）。 */
function syncRunDefaults() {
  runTopK.value = props.kb.topK ?? 5
  runThreshold.value = props.kb.similarityThreshold ?? 0.5
  runQueryMode.value = props.kb.queryMode ?? 'rewrite'
  runMultiQueryCount.value = props.kb.multiQueryCount ?? 3
  runHybridEnabled.value = props.kb.hybridEnabled ?? true
  runHybridFusion.value = props.kb.hybridFusion ?? 'weighted_rrf'
  runHybridVectorWeight.value = props.kb.hybridVectorWeight ?? 0.5
  runHybridKeywordWeight.value = props.kb.hybridKeywordWeight ?? 0.5
  runHybridRrfK.value = props.kb.hybridRrfK ?? 60
  runHybridVectorTopK.value = props.kb.hybridVectorTopK ?? 10
  runHybridKeywordTopK.value = props.kb.hybridKeywordTopK ?? 10
  runHybridKeywordMinMatch.value = props.kb.hybridKeywordMinMatch ?? 0.2
  runRerankEnabled.value = props.kb.rerankEnabled ?? false
  runRerankCandidateTopK.value = props.kb.rerankCandidateTopK ?? 20
  runRerankScoreThreshold.value = props.kb.rerankScoreThreshold ?? 0
  runShowHybridParams.value = false
}

/** 加载评估用例。 */
async function loadCases() {
  casesLoading.value = true
  try {
    cases.value = (await knowledgeEvalApi.listCases(props.kb.id)) ?? []
  } catch {
    /* ragClient 已提示 */
  } finally {
    casesLoading.value = false
  }
}

/** 加载运行历史。 */
async function loadRuns() {
  runsLoading.value = true
  try {
    runs.value = (await knowledgeEvalApi.listRuns(props.kb.id)) ?? []
    const existing = new Set(runs.value.map((run) => run.id))
    compareSelection.value = compareSelection.value.filter((id) => existing.has(id))
  } catch {
    /* ragClient 已提示 */
  } finally {
    runsLoading.value = false
  }
}

/** 首次或切库加载。 */
async function loadAll() {
  resetPanel()
  await Promise.all([loadCases(), loadRuns()])
  syncPolling()
}

/** 同步轮询：存在进行中运行时每 2 秒刷新历史与详情。 */
function syncPolling() {
  if (disposed) {
    stopPolling()
    return
  }
  if (activeRun.value && !pollTimer) {
    pollTimer = setInterval(pollTick, 2000)
  } else if (!activeRun.value) {
    stopPolling()
  }
}

/** 停止轮询。 */
function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = undefined
  }
}

/** 轮询一次：刷新历史；查看中的运行进入终态时刷新详情。 */
async function pollTick() {
  await loadRuns()
  if (disposed) return
  if (detailDrawerOpen.value && viewingRunId.value) {
    const summary = runs.value.find((run) => run.id === viewingRunId.value)
    if (summary && !isActiveStatus(summary.status)
        && currentRun.value?.run.status !== summary.status) {
      await refreshDetail()
    }
  }
  syncPolling()
}

/** 运行详情抽屉关闭后释放当前详情，避免 KPI 区停留在旧运行快照。 */
function handleDetailClosed() {
  detailDrawerOpen.value = false
  currentRun.value = null
  viewingRunId.value = ''
}

/** 静默刷新当前详情。 */
async function refreshDetail() {
  if (!viewingRunId.value) return
  try {
    currentRun.value = await knowledgeEvalApi.getRun(viewingRunId.value)
  } catch {
    /* ragClient 已提示 */
  }
}

/** 打开运行详情抽屉。 */
async function openRunDetail(runId: string) {
  viewingRunId.value = runId
  currentRun.value = null
  detailDrawerOpen.value = true
  detailLoading.value = true
  expandedResultHits.value = {}
  try {
    currentRun.value = await knowledgeEvalApi.getRun(runId)
  } catch {
    /* ragClient 已提示 */
  } finally {
    detailLoading.value = false
  }
}

/** 启动一次异步评估运行。 */
async function startRun() {
  if (cases.value.length === 0) {
    ElMessage.warning('请先添加评估用例')
    return
  }
  if (runHybridEnabled.value && runHybridVectorWeight.value + runHybridKeywordWeight.value <= 0) {
    ElMessage.warning('向量权重与关键词权重不能同时为 0')
    return
  }
  starting.value = true
  try {
    await knowledgeEvalApi.startRun({
      kbId: props.kb.id,
      topK: runTopK.value,
      similarityThreshold: runThreshold.value,
      queryMode: runQueryMode.value,
      multiQueryCount: runMultiQueryCount.value,
      hybridEnabled: runHybridEnabled.value,
      hybridFusion: runHybridFusion.value,
      hybridVectorWeight: runHybridVectorWeight.value,
      hybridKeywordWeight: runHybridKeywordWeight.value,
      hybridRrfK: runHybridRrfK.value,
      hybridVectorTopK: runHybridVectorTopK.value,
      hybridKeywordTopK: runHybridKeywordTopK.value,
      hybridKeywordMinMatch: runHybridKeywordMinMatch.value,
      rerankEnabled: runRerankEnabled.value,
      rerankCandidateTopK: runRerankCandidateTopK.value,
      rerankScoreThreshold: runRerankScoreThreshold.value,
    })
    currentRun.value = null
    viewingRunId.value = ''
    ElMessage.success('已提交评估运行')
    await loadRuns()
    if (disposed) return
    syncPolling()
  } catch {
    /* ragClient 已提示 */
  } finally {
    starting.value = false
  }
}

/** 选择/取消用于对比的运行，最多两次。 */
function toggleCompare(run: RagEvalRunSummary) {
  if (run.status !== 'SUCCEEDED') {
    ElMessage.warning('只能选择已完成的运行进行对比')
    return
  }
  const index = compareSelection.value.indexOf(run.id)
  if (index >= 0) {
    compareSelection.value.splice(index, 1)
  } else {
    if (compareSelection.value.length >= 2) {
      compareSelection.value.shift()
    }
    compareSelection.value.push(run.id)
  }
  compareResult.value = null
}

/** 对比两次已完成运行。 */
async function compareRunsNow() {
  if (compareSelection.value.length !== 2) return
  comparing.value = true
  try {
    // 按创建时间升序确定基准/目标，避免依赖点击顺序导致差值方向相反
    const selected = compareSelection.value
      .map((id) => runs.value.find((run) => run.id === id))
      .filter((run): run is RagEvalRunSummary => !!run)
      .sort((a, b) => `${a.createdAt ?? ''}|${a.id}`.localeCompare(`${b.createdAt ?? ''}|${b.id}`))
    if (selected.length !== 2) return
    compareResult.value = await knowledgeEvalApi.compareRuns(
      selected[0].id, selected[1].id)
  } catch {
    /* ragClient 已提示 */
  } finally {
    comparing.value = false
  }
}

/** 打开新增用例弹窗。 */
function openCreateCase() {
  editingCaseId.value = ''
  caseQuery.value = ''
  caseAnswer.value = ''
  selectedChunks.value = []
  prepareChunkPicker()
  caseDialogOpen.value = true
}

/** 打开编辑用例弹窗。 */
function openEditCase(row: RagEvalCase) {
  editingCaseId.value = row.id
  caseQuery.value = row.query
  caseAnswer.value = row.groundTruthAnswer ?? ''
  selectedChunks.value = (row.expectedChunks ?? []).map((chunk) => ({ ...chunk }))
  prepareChunkPicker()
  caseDialogOpen.value = true
}

/** 重置 chunk 选择器并加载文档列表。 */
function prepareChunkPicker() {
  docList.value = []
  selectedDocId.value = ''
  docChunks.value = []
  chunkCache.value = {}
  ensureDocs()
}

/** 加载当前知识库文档列表，默认选中首个文档。 */
async function ensureDocs() {
  docsLoading.value = true
  try {
    docList.value = (await knowledgeApi.documents(props.kb.id)) ?? []
    const firstReady = docList.value.find((doc) => doc.status === 'READY') ?? docList.value[0]
    if (firstReady) {
      selectedDocId.value = firstReady.id
      await loadDocChunks(firstReady.id)
    }
  } catch {
    /* ragClient 已提示 */
  } finally {
    docsLoading.value = false
  }
}

/** 切换文档时加载分段。 */
async function handleDocChange(docId: string) {
  await loadDocChunks(docId)
}

/** 加载某文档分段（带缓存）。 */
async function loadDocChunks(docId: string) {
  if (!docId) {
    docChunks.value = []
    return
  }
  const cached = chunkCache.value[docId]
  if (cached) {
    docChunks.value = cached
    return
  }
  docChunksLoading.value = true
  try {
    const result = await knowledgeApi.listChunks(docId)
    const chunks = result.chunks ?? []
    chunkCache.value = { ...chunkCache.value, [docId]: chunks }
    docChunks.value = chunks
  } catch {
    docChunks.value = []
  } finally {
    docChunksLoading.value = false
  }
}

/** 是否已选某 chunk。 */
function isChunkSelected(chunkId: string) {
  return selectedChunks.value.some((chunk) => chunk.chunkId === chunkId)
}

/** checkbox 变化时增删已选 chunk。 */
function onChunkCheck(chunk: DocumentChunkItem, event: Event) {
  const checked = (event.target as HTMLInputElement).checked
  if (checked) {
    if (!isChunkSelected(chunk.chunkId)) {
      selectedChunks.value.push({
        chunkId: chunk.chunkId,
        documentId: selectedDocId.value,
        filename: currentDocName.value,
        position: chunk.position,
      })
    }
  } else {
    removeSelectedChunk(chunk.chunkId)
  }
}

/** 移除已选 chunk。 */
function removeSelectedChunk(chunkId: string) {
  selectedChunks.value = selectedChunks.value.filter((chunk) => chunk.chunkId !== chunkId)
}

/** 保存用例。 */
async function saveCase() {
  const query = caseQuery.value.trim()
  if (!query) {
    ElMessage.warning('请输入问题')
    return
  }
  if (query.length > 1000) {
    ElMessage.warning('问题不能超过 1000 字')
    return
  }
  if (selectedChunks.value.length === 0) {
    ElMessage.warning('请至少选择 1 个期望命中的 chunk')
    return
  }
  savingCase.value = true
  try {
    const payload = {
      kbId: props.kb.id,
      query,
      groundTruthAnswer: caseAnswer.value.trim() || null,
      expectedChunks: selectedChunks.value.map((chunk) => ({ chunkId: chunk.chunkId })),
    }
    if (editingCaseId.value) {
      await knowledgeEvalApi.updateCase(editingCaseId.value, payload)
    } else {
      await knowledgeEvalApi.createCase(payload)
    }
    ElMessage.success('已保存评估用例')
    caseDialogOpen.value = false
    await loadCases()
  } catch {
    /* ragClient 已提示 */
  } finally {
    savingCase.value = false
  }
}

/** 删除用例。 */
async function deleteCaseRow(row: RagEvalCase) {
  try {
    await ElMessageBox.confirm(`确定删除评估用例“${row.query}”？`, '删除用例', { type: 'warning' })
  } catch {
    return
  }
  try {
    await knowledgeEvalApi.deleteCase(row.id)
    ElMessage.success('已删除')
    await loadCases()
  } catch {
    /* ragClient 已提示 */
  }
}

/** 触发导入文件选择。 */
function triggerImport() {
  importInputRef.value?.click()
}

/** 读取 JSON 导入文件并调用导入接口。 */
async function handleImportFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    const text = await file.text()
    let parsed: unknown
    try {
      parsed = JSON.parse(text)
    } catch {
      ElMessage.error('JSON 解析失败，请检查文件格式')
      return
    }
    const rawCases = Array.isArray(parsed)
      ? parsed
      : (parsed as { cases?: unknown })?.cases
    if (!Array.isArray(rawCases) || rawCases.length === 0) {
      ElMessage.error('导入文件缺少 cases 数组')
      return
    }
    importing.value = true
    const result = await knowledgeEvalApi.importCases({
      kbId: props.kb.id,
      cases: rawCases as RagEvalCaseExport['cases'],
    })
    ElMessage.success(`已导入 ${result.imported} 条评估用例`)
    await loadCases()
  } catch {
    /* ragClient 已提示 */
  } finally {
    importing.value = false
    input.value = ''
  }
}

/** 导出评估用例为 JSON 文件。 */
async function exportCases() {
  exporting.value = true
  try {
    const data = await knowledgeEvalApi.exportCases(props.kb.id)
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    const safeName = props.kb.name.replace(/[\\/:*?"<>|]/g, '_')
    link.href = url
    link.download = `rag-eval-${safeName}.json`
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('已导出评估用例')
  } catch {
    /* ragClient 已提示 */
  } finally {
    exporting.value = false
  }
}

/** 展开/收起单题命中文本。 */
function toggleResultHit(resultId: string, idx: number) {
  const key = `${resultId}-${idx}`
  expandedResultHits.value = {
    ...expandedResultHits.value,
    [key]: !expandedResultHits.value[key],
  }
}

/** 单题命中文本是否展开。 */
function isResultHitExpanded(resultId: string, idx: number) {
  return !!expandedResultHits.value[`${resultId}-${idx}`]
}

/** 全局异步任务终态回调：评估任务结束后刷新历史与详情。 */
async function onJobTerminal(job: AsyncJob) {
  if (disposed) return
  if (job.jobType !== 'rag_eval_run') return
  await loadRuns()
  if (detailDrawerOpen.value && viewingRunId.value) {
    await refreshDetail()
  }
  syncPolling()
}

watch(() => props.kb.id, () => { loadAll() }, { immediate: true })
watch(() => [
  props.kb.topK, props.kb.similarityThreshold, props.kb.queryMode, props.kb.multiQueryCount,
  props.kb.hybridEnabled, props.kb.hybridFusion, props.kb.hybridVectorWeight,
  props.kb.hybridKeywordWeight, props.kb.hybridRrfK, props.kb.hybridVectorTopK,
  props.kb.hybridKeywordTopK, props.kb.hybridKeywordMinMatch,
  props.kb.rerankEnabled, props.kb.rerankCandidateTopK, props.kb.rerankScoreThreshold,
], () => { syncRunDefaults() })
unsubscribeJob = notifyStore.onJobTerminal(onJobTerminal)

onUnmounted(() => {
  disposed = true
  stopPolling()
  unsubscribeJob?.()
})
</script>

<style scoped lang="less">
.eval-panel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.eval-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  flex-wrap: wrap;

  h2 {
    margin: 0 0 4px;
    font-size: 18px;
    color: #303133;
  }
}

.eval-hint {
  margin: 0;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}

.run-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 13px;
  color: #606266;
}

.control-label {
  font-size: 13px;
  color: #606266;
}

.rerank-inline {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: nowrap;
}

.hybrid-params {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  background: #fafafa;
  font-size: 12px;
  color: #606266;
}

.param-mode {
  font-size: 11px;
  color: #909399;
  line-height: 1.4;
}

.param-fallback {
  font-size: 11px;
  color: #e6a23c;
  line-height: 1.4;
}

.fallback-tag {
  margin-left: 6px;
}

.run-alert {
  margin-bottom: 2px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(120px, 1fr));
  gap: 10px;

  &.compact {
    margin: 10px 0 14px;
  }
}

.metric-card {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 10px 12px;
  background: #fff;
}

.metric-label {
  font-size: 12px;
  color: #909399;
}

.metric-value {
  margin-top: 2px;
  font-size: 22px;
  font-weight: 700;
  color: #1f2328;
  line-height: 1.3;
}

.metric-sub {
  margin-top: 2px;
  font-size: 11px;
  color: #909399;
}

.eval-section {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 12px 14px;
  background: #fff;
}

.section-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;

  h3 {
    margin: 0;
    font-size: 15px;
    color: #303133;
  }
}

.section-count {
  margin-left: 6px;
  font-size: 12px;
  font-weight: 400;
  color: #909399;
}

.section-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.compare-tip {
  font-size: 12px;
  color: #909399;
}

.chunk-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.hidden-input {
  display: none;
}

.compare-panel {
  border: 1px solid #d9ecff;
  border-radius: 8px;
  padding: 12px 14px;
  background: #f5faff;
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(120px, 1fr));
  gap: 10px;
}

.compare-card {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 8px 10px;
  background: #fff;
}

.compare-values {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  font-size: 15px;
  font-weight: 600;
  color: #303133;

  .arrow {
    color: #909399;
    font-weight: 400;
  }
}

.compare-delta {
  margin-top: 2px;
  font-size: 12px;
  font-weight: 600;

  &.positive {
    color: #1a7f37;
  }

  &.negative {
    color: #cf222e;
  }

  &.neutral {
    color: #909399;
  }
}

.chunk-picker {
  width: 100%;
}

.chunk-picker-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}

.chunk-picker-tip {
  font-size: 12px;
  color: #909399;
}

.selected-chunks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.chunk-list {
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  padding: 8px;
  max-height: 240px;
  overflow-y: auto;
  background: #fafafa;
}

.chunk-item {
  display: flex;
  gap: 8px;
  padding: 7px 4px;
  border-bottom: 1px solid #eef1f5;

  &:last-child {
    border-bottom: 0;
  }
}

.chunk-item-body {
  min-width: 0;
  flex: 1;
}

.chunk-item-title {
  display: flex;
  gap: 8px;
  font-size: 13px;
  color: #303133;
}

.chunk-item-summary {
  margin-top: 3px;
  font-size: 12px;
  color: #606266;
  white-space: pre-wrap;
  word-break: break-word;
}

.chunk-item-text {
  margin-top: 3px;
  font-size: 12px;
  color: #909399;
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.empty-tip {
  color: #909399;
  font-size: 13px;
  padding: 12px 4px;
}

.detail-body {
  min-height: 120px;
}

.detail-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.detail-id {
  color: #909399;
  font-size: 12px;
}

.snapshot-box {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px 16px;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 10px 12px;
  background: #fafafa;
  font-size: 12px;
  color: #606266;

  span {
    color: #909399;
    margin-right: 6px;
  }
}

.detail-subtitle {
  margin: 12px 0 8px;
  font-size: 14px;
  color: #303133;
}

.result-expand {
  padding: 6px 10px 10px 24px;
}

.expected-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}

.hit-card {
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 8px 10px;
  margin-top: 6px;
  background: #fafafa;
}

.hit-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
}

.hit-file {
  color: #303133;
  font-weight: 600;
}

.hit-score {
  color: #909399;
}

.hit-chunk-id {
  margin-top: 3px;
  font-size: 11px;
  color: #909399;
  word-break: break-all;
}

.hit-text {
  margin: 5px 0 0;
  font-size: 12px;
  color: #303133;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;

  &.expanded {
    display: block;
    -webkit-line-clamp: unset;
    overflow: visible;
  }
}

.hit-summary {
  margin-top: 4px;
  font-size: 12px;
  color: #606266;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 960px) {
  .metric-grid,
  .compare-grid {
    grid-template-columns: repeat(2, minmax(120px, 1fr));
  }

  .snapshot-box {
    grid-template-columns: 1fr;
  }
}
</style>
