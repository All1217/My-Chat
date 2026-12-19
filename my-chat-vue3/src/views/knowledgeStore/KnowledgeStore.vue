<template>
  <div class="ks-layout">
    <aside class="ks-sidebar">
      <div class="sidebar-header">
        <h2>知识库</h2>
        <el-button type="primary" :icon="Plus" circle size="small" @click="showCreateDialog = true" />
      </div>
      <el-menu :default-active="activeKbId" class="ks-menu" @select="handleSelectKb">
        <el-menu-item v-for="kb in kbList" :key="kb.id" :index="kb.id">
          <span class="kb-name">{{ kb.name }}</span>
          <el-button link type="danger" size="small" class="delete-btn" :icon="Delete"
            @click.stop="handleDeleteKb(kb.id)" />
        </el-menu-item>
        <el-menu-item v-if="kbList.length === 0" disabled>
          暂无知识库，点击右上角 + 新建
        </el-menu-item>
      </el-menu>
    </aside>

    <main class="ks-content">
      <div class="top-bar">
        <span class="current-kb-title" v-if="currentKb">{{ currentKb.name }}</span>
        <span v-else class="current-kb-title">请选择一个知识库</span>
        <div class="top-actions">
          <el-button :icon="Setting" :disabled="!currentKb" @click="openSettings">
            设置
          </el-button>
          <el-button :icon="Search" :disabled="!currentKb" :type="mainView === 'retrieve' ? 'primary' : 'default'"
            @click="toggleRetrieveTest">
            召回测试
          </el-button>
          <el-button :icon="DataAnalysis" :disabled="!currentKb" :type="mainView === 'eval' ? 'primary' : 'default'"
            @click="toggleEval">
            评估
          </el-button>
          <el-button type="primary" :icon="Upload" :disabled="!currentKb" @click="showUploadDialog = true">
            上传文档
          </el-button>
          <el-button type="success" :icon="ChatDotRound" :disabled="!currentKb" @click="goChat">
            开始问答
          </el-button>
          <el-button type="primary" :icon="ArrowLeft" @click="$router.push({ name: 'lobby' })">
            回到大厅
          </el-button>
          <el-button type="primary" :icon="House" @click="$router.push({ name: 'home' })">
            回到首页
          </el-button>
        </div>
      </div>

      <div class="content-area">
        <template v-if="currentKb && mainView === 'retrieve'">
          <div class="retrieve-panel">
            <p class="retrieve-hint">模拟用户提问，只看检索命中的片段和分数，不调用回答模型。topK / 阈值 / 查询优化 / 混合检索仅本次有效；默认读取知识库设置。</p>
            <div class="retrieve-form">
              <el-input v-model="retrieveQuery" type="textarea" :rows="3" maxlength="1000" show-word-limit
                placeholder="输入要检索的问题，例如：Java 三大特性" @keydown.ctrl.enter="runRetrieveTest" />
              <div class="retrieve-params">
                <span>topK</span>
                <el-input-number v-model="retrieveTopK" :min="1" :max="20" />
                <span>相似度阈值</span>
                <el-input-number v-model="retrieveThreshold" :min="0" :max="1" :step="0.05" :precision="2" />
                <span>查询优化</span>
                <el-select v-model="retrieveQueryMode" size="small" style="width: 130px">
                  <el-option label="关闭" value="off" />
                  <el-option label="Query 改写" value="rewrite" />
                  <el-option label="Multi-Query" value="multi_query" />
                </el-select>
                <template v-if="retrieveQueryMode === 'multi_query'">
                  <span>变体数</span>
                  <el-input-number v-model="retrieveMultiQueryCount" :min="1" :max="5" size="small" />
                </template>
                <span>混合检索</span>
                <el-switch v-model="retrieveHybridEnabled" size="small" />
                <el-button v-if="retrieveHybridEnabled" link type="primary" size="small"
                  @click="retrieveShowHybridParams = !retrieveShowHybridParams">
                  {{ retrieveShowHybridParams ? '收起混合参数' : '混合参数' }}
                </el-button>
                <span class="rerank-inline">
                  <span>精排</span>
                  <el-switch v-model="retrieveRerankEnabled" size="small" />
                  <template v-if="retrieveRerankEnabled">
                    <span>候选池</span>
                    <el-input-number v-model="retrieveRerankCandidateTopK" :min="1" :max="50" size="small" />
                    <span>阈值</span>
                    <el-input-number v-model="retrieveRerankScoreThreshold" :min="0" :max="1" :step="0.05"
                      :precision="2" size="small" />
                  </template>
                </span>
                <el-button type="primary" :loading="retrieveLoading" :disabled="!retrieveQuery.trim()"
                  @click="runRetrieveTest">
                  测试
                </el-button>
              </div>
              <div v-if="retrieveHybridEnabled && retrieveShowHybridParams" class="hybrid-params">
                <span>融合方式</span>
                <el-select v-model="retrieveHybridFusion" size="small" style="width: 140px">
                  <el-option label="加权 RRF" value="weighted_rrf" />
                  <el-option label="标准 RRF" value="rrf" />
                </el-select>
                <span>向量权重</span>
                <el-input-number v-model="retrieveHybridVectorWeight" :min="0" :max="1" :step="0.05"
                  :precision="2" size="small" />
                <span>关键词权重</span>
                <el-input-number v-model="retrieveHybridKeywordWeight" :min="0" :max="1" :step="0.05"
                  :precision="2" size="small" />
                <span>RRF k</span>
                <el-input-number v-model="retrieveHybridRrfK" :min="1" :max="100" size="small" />
                <span>向量候选</span>
                <el-input-number v-model="retrieveHybridVectorTopK" :min="1" :max="50" size="small" />
                <span>关键词候选</span>
                <el-input-number v-model="retrieveHybridKeywordTopK" :min="1" :max="50" size="small" />
                <span>最低匹配</span>
                <el-input-number v-model="retrieveHybridKeywordMinMatch" :min="0" :max="1" :step="0.05"
                  :precision="2" size="small" />
              </div>
            </div>
            <el-alert v-if="retrieveRan && retrieveFallback" type="warning" :closable="false" show-icon
              title="查询改写失败，已回退到原问题检索" class="retrieve-alert" />
            <el-alert v-if="retrieveRan && retrieveKeywordFallback" type="warning" :closable="false" show-icon
              title="关键词检索失败，已回退纯向量检索" class="retrieve-alert" />
            <el-alert v-if="retrieveRan && retrieveRerankFallback" type="warning" :closable="false" show-icon
              title="精排调用失败，已回退融合顺序" class="retrieve-alert" />
            <div v-if="retrieveRan" class="retrieve-hybrid-summary">
              <el-tag size="small" :type="retrieveHybridEnabled ? 'success' : 'info'">
                {{ retrieveHybridEnabled ? '混合检索' : '纯向量' }}
              </el-tag>
              <template v-if="retrieveHybridEnabled">
                <span class="hybrid-summary-text">
                  {{ fusionLabel(retrieveHybridFusion) }} · 向量 {{ retrieveHybridVectorWeight }} / 关键词 {{ retrieveHybridKeywordWeight }}
                </span>
                <el-tag v-for="ch in retrieveChannels" :key="ch" size="small" type="info">
                  {{ channelLabel(ch) }}
                </el-tag>
              </template>
              <el-tag v-if="retrieveRerankEnabled" size="small" type="warning">
                精排(候选 {{ retrieveRerankCandidateTopK }}/阈值 {{ retrieveRerankScoreThreshold }})
              </el-tag>
            </div>
            <div v-if="retrieveRan && retrieveEffectiveQueries.length > 0" class="retrieve-queries">
              <span class="queries-label">实际检索查询（{{ retrieveEffectiveQueries.length }}）</span>
              <el-tag v-for="(q, qIdx) in retrieveEffectiveQueries" :key="qIdx" size="small" type="info"
                class="query-tag">
                {{ q }}
              </el-tag>
            </div>
            <el-empty v-if="retrieveRan && retrieveHits.length === 0" description="无命中片段，可降低相似度阈值后再试" />
            <ul v-else-if="retrieveHits.length > 0" class="retrieve-hits">
              <li v-for="(hit, idx) in retrieveHits" :key="idx" class="retrieve-hit">
                <div class="hit-meta">
                  <el-tag size="small" type="success">{{ formatScore(hit.score) }}</el-tag>
                  <el-tag v-for="src in hit.retrievalSources ?? []" :key="src" size="small"
                    :type="src === 'keyword' ? 'warning' : 'info'">
                    {{ channelLabel(src) }}
                  </el-tag>
                  <el-tag v-if="hit.vectorScore != null" size="small" type="info">
                    向量 {{ formatScore(hit.vectorScore) }}
                  </el-tag>
                  <el-tag v-if="hit.keywordScore != null" size="small" type="warning">
                    关键词 {{ formatScore(hit.keywordScore) }}
                  </el-tag>
                  <el-tag v-if="hit.fusionScore != null" size="small" type="warning">
                    融合 {{ formatScore(hit.fusionScore) }}
                  </el-tag>
                  <el-tag v-if="hit.rerankScore != null" size="small" type="warning">
                    精排 {{ formatScore(hit.rerankScore) }}
                  </el-tag>
                  <span class="hit-file">{{ hit.filename || '未知文件' }}</span>
                </div>
                <div v-if="hit.summary" class="hit-summary-block">
                  <div class="hit-summary-label">摘要</div>
                  <p class="hit-summary" :class="{ expanded: expandedSummaries.has(idx) }">{{ hit.summary }}</p>
                  <el-button v-if="(hit.summary || '').length > 80" link type="primary" size="small"
                    @click="toggleSummaryExpand(idx)">
                    {{ expandedSummaries.has(idx) ? '收起摘要' : '展开摘要' }}
                  </el-button>
                </div>
                <p class="hit-text" :class="{ expanded: expandedHits.has(idx) }">{{ hit.text }}</p>
                <el-button v-if="(hit.text || '').length > 180" link type="primary" size="small"
                  @click="toggleHitExpand(idx)">
                  {{ expandedHits.has(idx) ? '收起' : '展开' }}
                </el-button>
              </li>
            </ul>
          </div>
        </template>
        <template v-else-if="currentKb && mainView === 'eval'">
          <RagEvaluationPanel :kb="currentKb" />
        </template>
        <el-table :data="docList" v-else-if="currentKb" stripe style="width: 100%" empty-text="暂无文档，点击上方上传">
          <el-table-column prop="filename" label="文件名" min-width="200" />
          <el-table-column prop="fileType" label="类型" width="80" />
          <el-table-column prop="fileSize" label="大小" width="100">
            <template #default="{ row }">
              {{ formatSize(row.fileSize) }}
            </template>
          </el-table-column>
          <el-table-column prop="chunkCount" label="分片数" width="80" />
          <el-table-column prop="status" label="状态" width="120">
            <template #default="{ row }">
              <el-tooltip v-if="row.status === 'FAILED' && row.errorMessage" :content="row.errorMessage"
                placement="top">
                <el-tag type="danger" size="small">{{ row.status }}</el-tag>
              </el-tooltip>
              <el-tag v-else :type="statusType(row.status)" size="small">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createdAt" label="上传时间" width="180" />
          <el-table-column label="操作" width="300" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" :icon="View"
                :disabled="row.status !== 'READY'" @click="openChunksDrawer(row)">
                查看分段
              </el-button>
              <el-button link type="primary" size="small" :icon="RefreshRight"
                :disabled="row.status === 'PROCESSING'" @click="handleReindexDoc(row)">
                重新向量化
              </el-button>
              <el-button link type="danger" size="small" :icon="Delete" @click="handleDeleteDoc(row.id)" />
            </template>
          </el-table-column>
        </el-table>
        <div v-else class="empty-hint">选择知识库后查看文档列表</div>
      </div>
    </main>

    <el-drawer v-model="showChunksDrawer" :title="chunksFilename || '分段'" size="480px" destroy-on-close>
      <div v-loading="chunksLoading">
        <el-empty v-if="!chunksLoading && chunkItems.length === 0" description="重新向量化后可查看分段" />
        <ul v-else-if="chunkItems.length > 0" class="retrieve-hits">
          <li v-for="(chunk, idx) in chunkItems" :key="chunk.position" class="retrieve-hit">
            <div class="hit-meta">
              <el-tag size="small">#{{ chunk.position + 1 }}</el-tag>
            </div>
            <div v-if="chunk.summary" class="hit-summary-block">
              <div class="hit-summary-label">摘要</div>
              <p class="hit-summary" :class="{ expanded: expandedChunkSummaries.has(idx) }">{{ chunk.summary }}</p>
              <el-button v-if="(chunk.summary || '').length > 80" link type="primary" size="small"
                @click="toggleChunkSummary(idx)">
                {{ expandedChunkSummaries.has(idx) ? '收起摘要' : '展开摘要' }}
              </el-button>
            </div>
            <p class="hit-text" :class="{ expanded: expandedChunkTexts.has(idx) }">{{ chunk.content }}</p>
            <el-button v-if="(chunk.content || '').length > 180" link type="primary" size="small"
              @click="toggleChunkText(idx)">
              {{ expandedChunkTexts.has(idx) ? '收起' : '展开' }}
            </el-button>
          </li>
        </ul>
      </div>
    </el-drawer>

    <el-dialog v-model="showUploadDialog" title="上传文档" width="520px" @closed="fileList = []">
      <el-upload drag multiple :auto-upload="false" accept=".pdf,.docx,.xlsx,.html,.htm,.txt,.md"
        v-model:file-list="fileList">
        <el-icon class="el-icon--upload">
          <UploadFilled />
        </el-icon>
        <div class="el-upload__text">拖拽文件到此处，或<em>点击选择</em>（最多 20 个）</div>
      </el-upload>
      <template #footer>
        <el-button @click="showUploadDialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="fileList.length === 0" @click="submitUpload">
          开始入库
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showSettingsDialog" title="知识库设置" width="560px">
      <el-form :model="settingsForm" label-width="120px">
        <el-form-item label="名称">
          <el-input v-model="settingsForm.name" placeholder="知识库名称" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="settingsForm.description" type="textarea" :rows="2" placeholder="可选描述" />
        </el-form-item>
        <el-divider content-position="left">入库切分</el-divider>
        <p class="settings-hint">单位为 token。修改后只影响之后新上传的文档。</p>
        <el-form-item label="切分大小">
          <el-input-number v-model="settingsForm.chunkSize" :min="64" :max="4000" :step="64" />
        </el-form-item>
        <el-form-item label="重叠大小">
          <el-input-number v-model="settingsForm.chunkOverlap" :min="0"
            :max="Math.max(0, settingsForm.chunkSize - 1)" />
        </el-form-item>
        <el-alert v-if="splitParamsChanged && docList.length > 0" type="warning" :closable="false" show-icon
          title="已入库文档不会自动按新切分重嵌，请在文档列表点击「重新向量化」。" class="settings-alert" />
        <el-divider content-position="left">检索</el-divider>
        <p class="settings-hint">立刻影响问答，无需重传文档。</p>
        <el-form-item label="返回条数 topK">
          <el-input-number v-model="settingsForm.topK" :min="1" :max="20" />
        </el-form-item>
        <el-form-item label="相似度阈值">
          <el-input-number v-model="settingsForm.similarityThreshold" :min="0" :max="1" :step="0.05" :precision="2" />
        </el-form-item>
        <el-form-item label="查询优化模式">
          <el-select v-model="settingsForm.queryMode" style="width: 200px">
            <el-option label="关闭" value="off" />
            <el-option label="Query 改写" value="rewrite" />
            <el-option label="Multi-Query" value="multi_query" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="settingsForm.queryMode === 'multi_query'" label="Multi-Query 变体数">
          <el-input-number v-model="settingsForm.multiQueryCount" :min="1" :max="5" />
        </el-form-item>
        <el-divider content-position="left">混合检索</el-divider>
        <el-form-item label="启用混合检索">
          <el-switch v-model="settingsForm.hybridEnabled" />
          <span class="settings-hint inline-hint">关闭时保持纯向量检索</span>
        </el-form-item>
        <template v-if="settingsForm.hybridEnabled">
          <el-form-item label="融合方式">
            <el-select v-model="settingsForm.hybridFusion" style="width: 200px">
              <el-option label="加权 RRF（weighted_rrf）" value="weighted_rrf" />
              <el-option label="标准 RRF（rrf）" value="rrf" />
            </el-select>
          </el-form-item>
          <el-form-item label="向量权重">
            <el-input-number v-model="settingsForm.hybridVectorWeight" :min="0" :max="1" :step="0.05"
              :precision="2" />
            <span class="settings-hint inline-hint">关键词权重</span>
            <el-input-number v-model="settingsForm.hybridKeywordWeight" :min="0" :max="1" :step="0.05"
              :precision="2" />
          </el-form-item>
          <el-form-item label="RRF k">
            <el-input-number v-model="settingsForm.hybridRrfK" :min="1" :max="100" />
            <span class="settings-hint inline-hint">向量候选 topK</span>
            <el-input-number v-model="settingsForm.hybridVectorTopK" :min="1" :max="50" />
          </el-form-item>
          <el-form-item label="关键词候选 topK">
            <el-input-number v-model="settingsForm.hybridKeywordTopK" :min="1" :max="50" />
          </el-form-item>
          <el-form-item label="关键词最低匹配">
            <el-input-number v-model="settingsForm.hybridKeywordMinMatch" :min="0" :max="1" :step="0.05"
              :precision="2" />
            <span class="settings-hint inline-hint">命中词数 / 总词数下限</span>
          </el-form-item>
          <p class="settings-hint">标准 RRF 两路等权，忽略权重；权重各 0–1 且不能同时为 0。关闭时参数保留但不生效。</p>
        </template>
        <p v-else class="settings-hint">混合检索已关闭：仅执行向量检索，混合参数保留但不生效。</p>
        <el-divider content-position="left">精排（Rerank）</el-divider>
        <el-form-item label="启用精排">
          <el-switch v-model="settingsForm.rerankEnabled" />
          <span class="settings-hint inline-hint">由服务端配置的百炼 qwen3-rerank 处理</span>
        </el-form-item>
        <template v-if="settingsForm.rerankEnabled">
          <el-form-item label="精排候选池">
            <el-input-number v-model="settingsForm.rerankCandidateTopK" :min="1" :max="50" />
            <span class="settings-hint inline-hint">融合后先取候选池再精排，最后截断 topK</span>
          </el-form-item>
          <el-form-item label="精排分数阈值">
            <el-input-number v-model="settingsForm.rerankScoreThreshold" :min="0" :max="1" :step="0.05"
              :precision="2" />
            <span class="settings-hint inline-hint">0 表示不过滤；分数为单次请求内相对分</span>
          </el-form-item>
        </template>
        <el-divider content-position="left">文档解析与增强</el-divider>
        <el-form-item label="解析模式">
          <el-select v-model="settingsForm.parseMode" style="width: 200px">
            <el-option label="结构化（默认）" value="structured" />
            <el-option label="基础纯文本" value="basic" />
            <el-option label="外部高保真（Docling）" value="external" />
          </el-select>
          <span class="settings-hint inline-hint">外部模式需服务端配置 DOCLING_BASE_URL，否则回退结构化</span>
        </el-form-item>
        <el-form-item label="切分策略">
          <el-select v-model="settingsForm.chunkStrategy" style="width: 200px">
            <el-option label="结构感知（默认）" value="structure" />
            <el-option label="Token 滑窗" value="token" />
          </el-select>
        </el-form-item>
        <el-form-item label="文档级 LLM 增强">
          <el-switch v-model="settingsForm.llmDocumentEnabled" />
          <span class="settings-hint inline-hint">每文档最多 1 次调用，抽取标题/摘要/标签/业务字段</span>
        </el-form-item>
        <el-form-item label="逐块 LLM 增强">
          <el-select v-model="settingsForm.llmChunkMode" style="width: 200px">
            <el-option label="关闭" value="off" />
            <el-option label="摘要" value="summary" />
            <el-option label="上下文前缀" value="contextual" />
            <el-option label="摘要 + 上下文前缀" value="summary_contextual" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务场景提示词">
          <el-input v-model="settingsForm.llmPrompt" type="textarea" :rows="2" maxlength="2000"
            show-word-limit placeholder="可选，例如：本库为合同文档，优先抽取合同编号、签约方、生效日期" />
        </el-form-item>
        <p class="settings-hint">修改解析/切分/LLM 增强只影响之后上传与重新入库的文档；已入库文档需点「重新向量化」后生效。</p>
      </el-form>
      <template #footer>
        <el-button @click="showSettingsDialog = false">取消</el-button>
        <el-button type="primary" :loading="savingSettings" @click="handleSaveSettings">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showCreateDialog" title="新建知识库" width="400px">
      <el-form :model="createForm" label-width="80px">
        <el-form-item label="名称">
          <el-input v-model="createForm.name" placeholder="知识库名称" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="createForm.description" type="textarea" :rows="3" placeholder="可选描述" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="showCreateDialog = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="handleCreateKb">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { UploadUserFile } from 'element-plus'
import { Plus, Upload, UploadFilled, Delete, House, ArrowLeft, ChatDotRound, Setting, RefreshRight, Search, View, DataAnalysis } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { knowledgeApi } from '@/api/knowledge'
import { useNotifyStore } from '@/stores/notify'
import type { KnowledgeBase, DocumentMeta, KnowledgeRetrieveHit, DocumentChunkItem } from '@/types/knowledgeStore/types'
import RagEvaluationPanel from './components/RagEvaluationPanel.vue'

const router = useRouter()
const notifyStore = useNotifyStore()

const submitting = ref(false)
const creating = ref(false)
const savingSettings = ref(false)
const showCreateDialog = ref(false)
const showUploadDialog = ref(false)
const showSettingsDialog = ref(false)
const fileList = ref<UploadUserFile[]>([])
const activeKbId = ref('')
const kbList = ref<KnowledgeBase[]>([])
const docList = ref<DocumentMeta[]>([])
const createForm = ref({ name: '', description: '' })
const settingsForm = ref({
  name: '',
  description: '',
  chunkSize: 800,
  chunkOverlap: 0,
  topK: 5,
  similarityThreshold: 0.5,
  queryMode: 'rewrite',
  multiQueryCount: 3,
  hybridEnabled: true,
  hybridFusion: 'weighted_rrf',
  hybridVectorWeight: 0.5,
  hybridKeywordWeight: 0.5,
  hybridRrfK: 60,
  hybridVectorTopK: 10,
  hybridKeywordTopK: 10,
  hybridKeywordMinMatch: 0.2,
  rerankEnabled: false,
  rerankCandidateTopK: 20,
  rerankScoreThreshold: 0,
  parseMode: 'structured',
  chunkStrategy: 'structure',
  llmDocumentEnabled: false,
  llmChunkMode: 'summary',
  llmPrompt: '',
})
const settingsSnapshot = ref({ chunkSize: 800, chunkOverlap: 0 })
const mainView = ref<'docs' | 'retrieve' | 'eval'>('docs')
const retrieveQuery = ref('')
const retrieveTopK = ref(5)
const retrieveThreshold = ref(0.5)
const retrieveQueryMode = ref('rewrite')
const retrieveMultiQueryCount = ref(3)
const retrieveHybridEnabled = ref(true)
const retrieveHybridFusion = ref('weighted_rrf')
const retrieveHybridVectorWeight = ref(0.5)
const retrieveHybridKeywordWeight = ref(0.5)
const retrieveHybridRrfK = ref(60)
const retrieveHybridVectorTopK = ref(10)
const retrieveHybridKeywordTopK = ref(10)
const retrieveHybridKeywordMinMatch = ref(0.2)
const retrieveShowHybridParams = ref(false)
const retrieveKeywordFallback = ref(false)
const retrieveRerankEnabled = ref(false)
const retrieveRerankCandidateTopK = ref(20)
const retrieveRerankScoreThreshold = ref(0)
const retrieveRerankFallback = ref(false)
const retrieveChannels = ref<string[]>([])
const retrieveEffectiveQueries = ref<string[]>([])
const retrieveFallback = ref(false)
const retrieveHits = ref<KnowledgeRetrieveHit[]>([])
const retrieveLoading = ref(false)
const retrieveRan = ref(false)
const expandedHits = ref(new Set<number>())
const expandedSummaries = ref(new Set<number>())
const showChunksDrawer = ref(false)
const chunksLoading = ref(false)
const chunksFilename = ref('')
const chunkItems = ref<DocumentChunkItem[]>([])
const expandedChunkSummaries = ref(new Set<number>())
const expandedChunkTexts = ref(new Set<number>())

const currentKb = computed(() => kbList.value.find(kb => kb.id === activeKbId.value))
const splitParamsChanged = computed(() =>
  settingsForm.value.chunkSize !== settingsSnapshot.value.chunkSize
  || settingsForm.value.chunkOverlap !== settingsSnapshot.value.chunkOverlap)

function statusType(status: string) {
  if (status === 'READY') return 'success'
  if (status === 'PROCESSING') return 'warning'
  return 'danger'
}

function formatSize(bytes: number) {
  if (!bytes) return '-'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB'
}

async function fetchKbList() {
  try {
    kbList.value = await knowledgeApi.list()
  } catch { /* 已 toast */ }
}

async function fetchDocList() {
  if (!activeKbId.value) { docList.value = []; return }
  try {
    docList.value = await knowledgeApi.documents(activeKbId.value)
  } catch { /* 已 toast */ }
}

function handleSelectKb(id: string) {
  activeKbId.value = id
  mainView.value = 'docs'
  resetRetrievePanel()
  fetchDocList()
}

function resetRetrievePanel() {
  retrieveQuery.value = ''
  retrieveHits.value = []
  retrieveRan.value = false
  retrieveEffectiveQueries.value = []
  retrieveFallback.value = false
  retrieveKeywordFallback.value = false
  retrieveRerankFallback.value = false
  retrieveChannels.value = []
  retrieveShowHybridParams.value = false
  expandedHits.value = new Set()
  expandedSummaries.value = new Set()
}

function toggleRetrieveTest() {
  if (!currentKb.value) return
  if (mainView.value === 'retrieve') {
    mainView.value = 'docs'
    return
  }
  retrieveTopK.value = currentKb.value.topK ?? 5
  retrieveThreshold.value = currentKb.value.similarityThreshold ?? 0.5
  retrieveQueryMode.value = currentKb.value.queryMode ?? 'rewrite'
  retrieveMultiQueryCount.value = currentKb.value.multiQueryCount ?? 3
  syncRetrieveHybridDefaults(currentKb.value)
  retrieveRerankEnabled.value = currentKb.value.rerankEnabled ?? false
  retrieveRerankCandidateTopK.value = currentKb.value.rerankCandidateTopK ?? 20
  retrieveRerankScoreThreshold.value = currentKb.value.rerankScoreThreshold ?? 0
  mainView.value = 'retrieve'
}

/** 将知识库混合检索配置同步为召回测试默认值。 */
function syncRetrieveHybridDefaults(kb: KnowledgeBase) {
  retrieveHybridEnabled.value = kb.hybridEnabled ?? true
  retrieveHybridFusion.value = kb.hybridFusion ?? 'weighted_rrf'
  retrieveHybridVectorWeight.value = kb.hybridVectorWeight ?? 0.5
  retrieveHybridKeywordWeight.value = kb.hybridKeywordWeight ?? 0.5
  retrieveHybridRrfK.value = kb.hybridRrfK ?? 60
  retrieveHybridVectorTopK.value = kb.hybridVectorTopK ?? 10
  retrieveHybridKeywordTopK.value = kb.hybridKeywordTopK ?? 10
  retrieveHybridKeywordMinMatch.value = kb.hybridKeywordMinMatch ?? 0.2
}

/** 切换评估看板与文档表。 */
function toggleEval() {
  if (!currentKb.value) return
  if (mainView.value === 'eval') {
    mainView.value = 'docs'
    return
  }
  resetRetrievePanel()
  mainView.value = 'eval'
}

function formatScore(score: number | null | undefined) {
  if (score == null || Number.isNaN(score)) return '-'
  return score.toFixed(4)
}

/** 混合融合方式显示标签。 */
function fusionLabel(value: string | null | undefined) {
  return value === 'rrf' ? '标准 RRF' : '加权 RRF'
}

/** 检索通道显示标签。 */
function channelLabel(value: string) {
  if (value === 'vector') return '向量'
  if (value === 'keyword') return '关键词'
  return value
}

function toggleHitExpand(idx: number) {
  const next = new Set(expandedHits.value)
  if (next.has(idx)) next.delete(idx)
  else next.add(idx)
  expandedHits.value = next
}

function toggleSummaryExpand(idx: number) {
  const next = new Set(expandedSummaries.value)
  if (next.has(idx)) next.delete(idx)
  else next.add(idx)
  expandedSummaries.value = next
}

function toggleChunkSummary(idx: number) {
  const next = new Set(expandedChunkSummaries.value)
  if (next.has(idx)) next.delete(idx)
  else next.add(idx)
  expandedChunkSummaries.value = next
}

function toggleChunkText(idx: number) {
  const next = new Set(expandedChunkTexts.value)
  if (next.has(idx)) next.delete(idx)
  else next.add(idx)
  expandedChunkTexts.value = next
}

/** 打开只读分段抽屉并拉取该文档切段 */
async function openChunksDrawer(row: DocumentMeta) {
  chunksFilename.value = row.filename
  chunkItems.value = []
  expandedChunkSummaries.value = new Set()
  expandedChunkTexts.value = new Set()
  showChunksDrawer.value = true
  chunksLoading.value = true
  try {
    const result = await knowledgeApi.listChunks(row.id)
    chunkItems.value = result.chunks ?? []
    if (result.filename) chunksFilename.value = result.filename
  } catch { /* 已 toast */ }
  chunksLoading.value = false
}

async function runRetrieveTest() {
  if (!currentKb.value) return
  const query = retrieveQuery.value.trim()
  if (!query) {
    ElMessage.warning('请输入要检索的问题')
    return
  }
  retrieveLoading.value = true
  try {
    const result = await knowledgeApi.retrieveTest({
      kbId: currentKb.value.id,
      query,
      topK: retrieveTopK.value,
      similarityThreshold: retrieveThreshold.value,
      queryMode: retrieveQueryMode.value,
      multiQueryCount: retrieveMultiQueryCount.value,
      hybridEnabled: retrieveHybridEnabled.value,
      hybridFusion: retrieveHybridFusion.value,
      hybridVectorWeight: retrieveHybridVectorWeight.value,
      hybridKeywordWeight: retrieveHybridKeywordWeight.value,
      hybridRrfK: retrieveHybridRrfK.value,
      hybridVectorTopK: retrieveHybridVectorTopK.value,
      hybridKeywordTopK: retrieveHybridKeywordTopK.value,
      hybridKeywordMinMatch: retrieveHybridKeywordMinMatch.value,
      rerankEnabled: retrieveRerankEnabled.value,
      rerankCandidateTopK: retrieveRerankCandidateTopK.value,
      rerankScoreThreshold: retrieveRerankScoreThreshold.value,
    })
    retrieveHits.value = result.hits ?? []
    retrieveEffectiveQueries.value = result.effectiveQueries ?? [query]
    retrieveFallback.value = !!result.rewriteFallback
    retrieveKeywordFallback.value = !!result.keywordFallback
    retrieveRerankFallback.value = !!result.rerankFallback
    retrieveChannels.value = result.retrievalChannels
      ?? (retrieveHybridEnabled.value ? ['vector', 'keyword'] : ['vector'])
    retrieveRan.value = true
    expandedHits.value = new Set()
    expandedSummaries.value = new Set()
  } catch { /* 已 toast */ }
  retrieveLoading.value = false
}

function openSettings() {
  const kb = currentKb.value
  if (!kb) return
  settingsForm.value = {
    name: kb.name,
    description: kb.description ?? '',
    chunkSize: kb.chunkSize ?? 800,
    chunkOverlap: kb.chunkOverlap ?? 0,
    topK: kb.topK ?? 5,
    similarityThreshold: kb.similarityThreshold ?? 0.5,
    queryMode: kb.queryMode ?? 'rewrite',
    multiQueryCount: kb.multiQueryCount ?? 3,
    hybridEnabled: kb.hybridEnabled ?? true,
    hybridFusion: kb.hybridFusion ?? 'weighted_rrf',
    hybridVectorWeight: kb.hybridVectorWeight ?? 0.5,
    hybridKeywordWeight: kb.hybridKeywordWeight ?? 0.5,
    hybridRrfK: kb.hybridRrfK ?? 60,
    hybridVectorTopK: kb.hybridVectorTopK ?? 10,
    hybridKeywordTopK: kb.hybridKeywordTopK ?? 10,
    hybridKeywordMinMatch: kb.hybridKeywordMinMatch ?? 0.2,
    rerankEnabled: kb.rerankEnabled ?? false,
    rerankCandidateTopK: kb.rerankCandidateTopK ?? 20,
    rerankScoreThreshold: kb.rerankScoreThreshold ?? 0,
    parseMode: kb.parseMode ?? 'structured',
    chunkStrategy: kb.chunkStrategy ?? 'structure',
    llmDocumentEnabled: kb.llmDocumentEnabled ?? false,
    llmChunkMode: kb.llmChunkMode ?? 'summary',
    llmPrompt: kb.llmPrompt ?? '',
  }
  settingsSnapshot.value = {
    chunkSize: settingsForm.value.chunkSize,
    chunkOverlap: settingsForm.value.chunkOverlap,
  }
  showSettingsDialog.value = true
}

async function handleSaveSettings() {
  if (!currentKb.value) return
  if (!settingsForm.value.name.trim()) {
    ElMessage.warning('请输入知识库名称')
    return
  }
  if (settingsForm.value.chunkOverlap >= settingsForm.value.chunkSize) {
    ElMessage.warning('重叠 token 数须小于切分大小')
    return
  }
  if (settingsForm.value.hybridEnabled
    && settingsForm.value.hybridVectorWeight + settingsForm.value.hybridKeywordWeight <= 0) {
    ElMessage.warning('向量权重与关键词权重不能同时为 0')
    return
  }
  savingSettings.value = true
  try {
    const updated = await knowledgeApi.update({
      id: currentKb.value.id,
      name: settingsForm.value.name.trim(),
      description: settingsForm.value.description,
      chunkSize: settingsForm.value.chunkSize,
      chunkOverlap: settingsForm.value.chunkOverlap,
      topK: settingsForm.value.topK,
      similarityThreshold: settingsForm.value.similarityThreshold,
      queryMode: settingsForm.value.queryMode,
      multiQueryCount: settingsForm.value.multiQueryCount,
      hybridEnabled: settingsForm.value.hybridEnabled,
      hybridFusion: settingsForm.value.hybridFusion,
      hybridVectorWeight: settingsForm.value.hybridVectorWeight,
      hybridKeywordWeight: settingsForm.value.hybridKeywordWeight,
      hybridRrfK: settingsForm.value.hybridRrfK,
      hybridVectorTopK: settingsForm.value.hybridVectorTopK,
      hybridKeywordTopK: settingsForm.value.hybridKeywordTopK,
      hybridKeywordMinMatch: settingsForm.value.hybridKeywordMinMatch,
      rerankEnabled: settingsForm.value.rerankEnabled,
      rerankCandidateTopK: settingsForm.value.rerankCandidateTopK,
      rerankScoreThreshold: settingsForm.value.rerankScoreThreshold,
      parseMode: settingsForm.value.parseMode,
      chunkStrategy: settingsForm.value.chunkStrategy,
      llmDocumentEnabled: settingsForm.value.llmDocumentEnabled,
      llmChunkMode: settingsForm.value.llmChunkMode,
      llmPrompt: settingsForm.value.llmPrompt,
    })
    const idx = kbList.value.findIndex(k => k.id === updated.id)
    if (idx >= 0) kbList.value[idx] = updated
    retrieveTopK.value = updated.topK ?? retrieveTopK.value
    retrieveThreshold.value = updated.similarityThreshold ?? retrieveThreshold.value
    retrieveQueryMode.value = updated.queryMode ?? retrieveQueryMode.value
    retrieveMultiQueryCount.value = updated.multiQueryCount ?? retrieveMultiQueryCount.value
    syncRetrieveHybridDefaults(updated)
    retrieveRerankEnabled.value = updated.rerankEnabled ?? false
    retrieveRerankCandidateTopK.value = updated.rerankCandidateTopK ?? 20
    retrieveRerankScoreThreshold.value = updated.rerankScoreThreshold ?? 0
    showSettingsDialog.value = false
    ElMessage.success('已保存')
  } catch { /* 已 toast */ }
  savingSettings.value = false
}

/** 跳转到聊天页面，并携带当前选中的知识库信息 */
function goChat() {
  if (!currentKb.value) return
  router.push({ name: 'chat', query: { kbId: currentKb.value.id, kbName: currentKb.value.name } })
}

async function handleCreateKb() {
  if (!createForm.value.name.trim()) {
    ElMessage.warning('请输入知识库名称')
    return
  }
  creating.value = true
  try {
    await knowledgeApi.create(createForm.value.name, createForm.value.description)
    showCreateDialog.value = false
    createForm.value = { name: '', description: '' }
    await fetchKbList()
  } catch { /* 已 toast */ }
  creating.value = false
}

async function handleDeleteKb(id: string) {
  try {
    await ElMessageBox.confirm('确定删除该知识库及其所有文档？', '确认', { type: 'warning' })
  } catch { return }
  try {
    await knowledgeApi.remove(id)
    if (activeKbId.value === id) {
      activeKbId.value = ''
      docList.value = []
      mainView.value = 'docs'
      resetRetrievePanel()
    }
    await fetchKbList()
  } catch { /* 已 toast */ }
}

async function submitUpload() {
  if (!activeKbId.value) return
  const files: File[] = []
  for (const item of fileList.value) {
    if (item.raw) files.push(item.raw)
  }
  if (files.length === 0) {
    ElMessage.warning('请选择文件')
    return
  }
  if (files.length > 20) {
    ElMessage.warning('单次最多上传 20 个文件')
    return
  }
  notifyStore.unlockSound()
  submitting.value = true
  try {
    const accepted = await knowledgeApi.uploadBatch(files, activeKbId.value)
    ElMessage.success(`已提交 ${accepted.length} 个文档，可离开本页`)
    showUploadDialog.value = false
    fileList.value = []
    await fetchDocList()
  } catch { /* 已 toast */ }
  submitting.value = false
}

let pollTimer: ReturnType<typeof setInterval> | undefined
function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = undefined
  }
}
function syncPolling() {
  const hasProcessing = docList.value.some(d => d.status === 'PROCESSING')
  if (hasProcessing && !pollTimer) {
    pollTimer = setInterval(() => { fetchDocList() }, 3000)
  } else if (!hasProcessing) {
    stopPolling()
  }
}

watch(docList, syncPolling, { deep: true })

let unsubTerminal: (() => void) | undefined

async function handleDeleteDoc(id: string) {
  try {
    await ElMessageBox.confirm('确定删除该文档及其向量数据？', '确认', { type: 'warning' })
  } catch { return }
  try {
    await knowledgeApi.deleteDocument(id)
    await fetchDocList()
  } catch { /* 已 toast */ }
}

async function handleReindexDoc(row: DocumentMeta) {
  try {
    await ElMessageBox.confirm(
      '将按当前知识库切分参数重新切段并覆盖向量，无需重新上传。',
      '重新向量化',
      { type: 'warning' },
    )
  } catch { return }
  try {
    await knowledgeApi.reindexDocument(row.id)
    ElMessage.success('已提交重新向量化')
    await fetchDocList()
  } catch { /* 已 toast */ }
}

onMounted(() => {
  fetchKbList()
  unsubTerminal = notifyStore.onJobTerminal((job) => {
    if (job.jobType === 'kb_ingest') fetchDocList()
  })
})

onUnmounted(() => {
  stopPolling()
  unsubTerminal?.()
})
</script>

<style scoped lang="less">
.ks-layout {
  display: flex;
  height: 100vh;
  background-color: #fff;

  .ks-sidebar {
    width: 240px;
    background: #fff;
    border-right: 1px solid #e4e7ed;
    display: flex;
    flex-direction: column;

    .sidebar-header {
      padding: 20px 16px 16px;
      border-bottom: 1px solid #ebeef5;
      display: flex;
      justify-content: space-between;
      align-items: center;

      h2 {
        font-size: 20px;
        font-weight: 700;
        color: #1a1a2e;
        margin: 0;
      }
    }

    .ks-menu {
      border-right: none;
      flex: 1;
      overflow-y: auto;

      .el-menu-item {
        display: flex;
        justify-content: space-between;
        align-items: center;
        font-size: 14px;
        color: #606266;

        .kb-name {
          flex: 1;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
        }

        .delete-btn {
          visibility: hidden;
          flex-shrink: 0;
        }

        &:hover .delete-btn {
          visibility: visible;
        }

        &.is-active {
          color: #437dff;
          background-color: #ecf5ff;
        }
      }
    }
  }

  .ks-content {
    flex: 1;
    display: flex;
    flex-direction: column;
    overflow: hidden;

    .top-bar {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 12px 24px;
      border-bottom: 1px solid #ebeef5;
      background: #fff;

      .current-kb-title {
        font-size: 18px;
        font-weight: 600;
        color: #303133;
      }

      .top-actions {
        display: flex;
        gap: 8px;
      }
    }

    .content-area {
      flex: 1;
      padding: 16px 24px;
      overflow-y: auto;

      .empty-hint {
        text-align: center;
        color: #909399;
        margin-top: 80px;
        font-size: 14px;
      }
    }
  }
}

.settings-hint {
  margin: 0 0 12px 120px;
  font-size: 12px;
  color: #909399;
  line-height: 1.5;
}

.settings-alert {
  margin: 0 0 16px 120px;
}

.retrieve-panel {
  max-width: 840px;
}

.retrieve-hint {
  margin: 0 0 16px;
  font-size: 13px;
  color: #909399;
  line-height: 1.5;
}

.retrieve-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 20px;
}

.retrieve-params {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: #606266;
}

.retrieve-alert {
  margin-bottom: 10px;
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

.retrieve-hybrid-summary {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  font-size: 12px;
}

.hybrid-summary-text {
  color: #909399;
}

.inline-hint {
  display: inline;
  margin: 0 8px;
}

.rerank-inline {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: nowrap;
}

.retrieve-queries {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  font-size: 12px;
  color: #606266;
}

.queries-label {
  color: #909399;
}

.query-tag {
  max-width: 100%;
  height: auto;
  white-space: normal;
  word-break: break-word;
}

.retrieve-hits {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.retrieve-hit {
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 12px 16px;
  background: #fafafa;
}

.hit-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.hit-file {
  font-size: 13px;
  color: #606266;
}

.hit-summary-block {
  margin-bottom: 8px;
}

.hit-summary-label {
  font-size: 12px;
  color: #909399;
  margin-bottom: 4px;
}

.hit-summary {
  margin: 0;
  font-size: 13px;
  color: #606266;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.hit-summary.expanded {
  display: block;
  -webkit-line-clamp: unset;
  overflow: visible;
}

.hit-text {
  margin: 0;
  font-size: 14px;
  color: #303133;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.hit-text.expanded {
  display: block;
  -webkit-line-clamp: unset;
  overflow: visible;
}
</style>
