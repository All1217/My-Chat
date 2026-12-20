<template>
  <div v-loading="loading" class="rp-edit">
    <div class="rp-edit-head">
      <div>
        <h2>{{ isNew ? '新建角色' : '编辑角色' }}</h2>
        <p>角色卡越具体，角色越稳定；建议写清楚说话方式、边界与开场情境。</p>
      </div>
      <div>
        <el-button @click="cancel">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
    </div>

    <RoleplayCardForm v-model="form" />

    <section class="rp-arc">
      <div class="rp-knowledge-head">
        <div>
          <h3>当前篇章 <span class="rp-kb-tag">新会话冻结</span></h3>
          <p>角色只在当前篇章（及通用 ALL）的知识库/世界书中活动；修改这里的值只影响之后新建的会话，不回溯已有会话。</p>
        </div>
        <div class="rp-arc-control">
          <span class="rp-arc-label">当前篇章</span>
          <el-select
            v-model="currentArc"
            filterable
            allow-create
            default-first-option
            size="small"
            placeholder="ALL 或篇章标识"
            style="width: 190px"
          >
            <el-option v-for="opt in arcOptions" :key="opt" :label="arcLabel(opt)" :value="opt" />
          </el-select>
        </div>
      </div>
    </section>

    <section class="rp-knowledge">
      <div class="rp-knowledge-head">
        <div>
          <h3>知识库 <span class="rp-kb-tag">可选</span></h3>
          <p>角色对话时按顺序检索这些资料；每条绑定可指定生效篇章（ALL=通用）。会话内可临时覆盖。</p>
        </div>
        <el-button text type="primary" @click="goKnowledgeStore">管理知识库 →</el-button>
      </div>
      <el-empty v-if="knowledgeBases.length === 0" description="还没有知识库；先去上传资料，再回来绑定">
        <el-button type="primary" @click="goKnowledgeStore">去知识库管理</el-button>
      </el-empty>
      <div v-else class="rp-kb-list">
        <div v-for="kb in knowledgeBases" :key="kb.id" class="rp-kb-row">
          <el-checkbox
            :model-value="isKbSelected(kb.id)"
            @change="toggleKb(kb.id, $event)"
          />
          <div class="rp-kb-main">
            <div class="rp-kb-name">{{ kb.name }}</div>
            <div class="rp-kb-desc">{{ kb.description || '暂无描述' }}</div>
          </div>
          <template v-if="isKbSelected(kb.id)">
            <el-tag size="small">#{{ kbOrder(kb.id) + 1 }}</el-tag>
            <span class="rp-arc-label">篇章</span>
            <el-select
              :model-value="bindingArcOf(kb.id)"
              size="small"
              filterable
              allow-create
              default-first-option
              style="width: 150px"
              @change="setKbArc(kb.id, $event)"
            >
              <el-option v-for="opt in arcOptions" :key="opt" :label="arcLabel(opt)" :value="opt" />
            </el-select>
            <el-button
              size="small"
              text
              :disabled="kbOrder(kb.id) === 0"
              @click="moveKb(kb.id, -1)"
            >
              上移
            </el-button>
            <el-button
              size="small"
              text
              :disabled="kbOrder(kb.id) === selectedBindings.length - 1"
              @click="moveKb(kb.id, 1)"
            >
              下移
            </el-button>
          </template>
        </div>
      </div>
    </section>

    <RoleplayLorebookPanel v-if="!isNew" :character-id="characterId" :character-arc="currentArc" />
    <div v-else class="rp-lore-hint">保存角色后即可配置世界书条目（关键词触发）。</div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { knowledgeApi } from '@/api/knowledge'
import { roleplayApi } from '@/apps/roleplay/api'
import RoleplayCardForm from '@/apps/roleplay/components/RoleplayCardForm.vue'
import RoleplayLorebookPanel from '@/apps/roleplay/components/RoleplayLorebookPanel.vue'
import type { RoleplayCardRequest } from '@/apps/roleplay/types'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const saving = ref(false)
const knowledgeBases = ref<Array<{ id: string; name: string; description?: string }>>([])
const selectedBindings = ref<Array<{ kbId: string; arc: string }>>([])
const currentArc = ref('ALL')

const isNew = computed(() => route.name === 'app-roleplay-new')
const characterId = computed(() => String(route.params.characterId || ''))

/** 篇章选项：ALL + 当前篇章 + 已绑定篇章；支持 allow-create 输入新篇章。 */
const arcOptions = computed(() => {
  const set = new Set<string>(['ALL', currentArc.value || 'ALL'])
  for (const binding of selectedBindings.value) {
    set.add(binding.arc || 'ALL')
  }
  return Array.from(set)
})

/** 篇章展示文案。 */
function arcLabel(arc: string) {
  return !arc || arc === 'ALL' ? 'ALL（通用）' : arc
}

/** 新增绑定时的默认篇章：当前角色篇章非 ALL 时取当前篇章，否则 ALL。 */
function defaultBindingArc() {
  return currentArc.value && currentArc.value !== 'ALL' ? currentArc.value : 'ALL'
}

/** 某知识库是否已绑定。 */
function isKbSelected(kbId: string) {
  return selectedBindings.value.some(binding => binding.kbId === kbId)
}

/** 某知识库首次出现的位置（用于 #序号、上移/下移）。 */
function kbOrder(kbId: string) {
  return selectedBindings.value.findIndex(binding => binding.kbId === kbId)
}

/** 某知识库当前展示的篇章（多条绑定时取第一条）。 */
function bindingArcOf(kbId: string) {
  const binding = selectedBindings.value.find(item => item.kbId === kbId)
  return binding?.arc || 'ALL'
}

/** 修改某知识库的绑定篇章；同 KB 多篇章时只改第一条展示绑定。 */
function setKbArc(kbId: string, arc: string | number | boolean) {
  const index = selectedBindings.value.findIndex(binding => binding.kbId === kbId)
  if (index < 0) return
  const next = [...selectedBindings.value]
  next[index] = { ...next[index], arc: String(arc || 'ALL') }
  selectedBindings.value = next
}

const form = reactive<RoleplayCardRequest>({
  name: '',
  tagline: '',
  description: '',
  personality: '',
  scenario: '',
  firstMessage: '',
  exampleDialogue: '',
  systemPrompt: '',
  tags: [],
  avatarUrl: null,
})

/** 切换知识库选中状态；选中顺序即检索优先级；新增默认取当前角色篇章。 */
function toggleKb(kbId: string, checked: boolean | string | number) {
  if (Boolean(checked)) {
    if (!isKbSelected(kbId)) {
      selectedBindings.value = [...selectedBindings.value, { kbId, arc: defaultBindingArc() }]
    }
    return
  }
  selectedBindings.value = selectedBindings.value.filter(binding => binding.kbId !== kbId)
}

/** 调整知识库顺序（上移/下移）。 */
function moveKb(kbId: string, delta: number) {
  const index = kbOrder(kbId)
  const target = index + delta
  if (index < 0 || target < 0 || target >= selectedBindings.value.length) return
  const next = [...selectedBindings.value]
  const [item] = next.splice(index, 1)
  next.splice(target, 0, item)
  selectedBindings.value = next
}

/** 去知识库管理页。 */
function goKnowledgeStore() {
  router.push({ name: 'store' })
}

/** 编辑时回填角色、当前篇章与知识库绑定。 */
async function load() {
  loading.value = true
  try {
    const [kbs, bindings, arc] = await Promise.all([
      knowledgeApi.list().catch(() => []),
      isNew.value
        ? Promise.resolve([])
        : roleplayApi.getCharacterKnowledge(characterId.value).catch(() => []),
      isNew.value
        ? Promise.resolve({ currentArc: 'ALL' })
        : roleplayApi.getCharacterArc(characterId.value).catch(() => ({ currentArc: 'ALL' })),
    ])
    knowledgeBases.value = kbs
    currentArc.value = arc?.currentArc || 'ALL'
    const available = new Set(kbs.map(kb => kb.id))
    selectedBindings.value = bindings
      .filter(binding => binding.enabled && available.has(binding.kbId))
      .sort((a, b) => a.priority - b.priority)
      .map(binding => ({ kbId: binding.kbId, arc: binding.arc || 'ALL' }))
    if (isNew.value) return
    const card = await roleplayApi.getCharacter(characterId.value)
    form.name = card.name
    form.tagline = card.tagline
    form.description = card.description
    form.personality = card.personality
    form.scenario = card.scenario
    form.firstMessage = card.firstMessage
    form.exampleDialogue = card.exampleDialogue
    form.systemPrompt = card.systemPrompt
    form.tags = card.tags ?? []
    form.avatarUrl = card.avatarUrl ?? null
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 保存角色，再保存当前篇章与知识库绑定，随后回到角色详情。 */
async function save() {
  if (!form.name.trim() || !form.description.trim() || !form.firstMessage.trim()) {
    ElMessage.warning('角色名、人设、开场白为必填')
    return
  }
  saving.value = true
  try {
    const saved = isNew.value
      ? await roleplayApi.createCharacter(form)
      : await roleplayApi.updateCharacter(characterId.value, form)
    // 先落角色当前篇章，再落绑定（绑定带 arc；空数组表示清空绑定）
    await roleplayApi.updateCharacterArc(saved.id, currentArc.value || 'ALL')
    // 选中顺序映射为优先级：越小越先；空数组表示清空绑定（最多 99 个库仍落在 1–999 内）
    const items = selectedBindings.value.map((binding, index) => ({
      kbId: binding.kbId,
      priority: (index + 1) * 10,
      enabled: true,
      arc: binding.arc || 'ALL',
    }))
    await roleplayApi.replaceCharacterKnowledge(saved.id, items)
    ElMessage.success('已保存')
    router.replace({ name: 'app-roleplay-character', params: { characterId: saved.id } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    saving.value = false
  }
}

/** 取消编辑。 */
function cancel() {
  if (isNew.value) {
    router.push({ name: 'app-roleplay-library' })
    return
  }
  router.push({ name: 'app-roleplay-character', params: { characterId: characterId.value } })
}

onMounted(load)
</script>

<style scoped lang="less">
.rp-edit {
  max-width: 900px;
  margin: 0 auto;
  padding: 24px;
}

.rp-edit-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;

  h2 {
    margin: 0 0 6px;
    font-size: 22px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 13px;
  }

  > div:last-child {
    display: flex;
    gap: 8px;
    flex-shrink: 0;
  }
}

.rp-knowledge {
  margin-top: 14px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 16px 18px;
}

.rp-arc {
  margin-top: 14px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 14px 18px;
}

.rp-arc-control {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.rp-arc-label {
  color: #8a8498;
  font-size: 12px;
  white-space: nowrap;
}

.rp-knowledge-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 10px;

  h3 {
    margin: 0 0 4px;
    font-size: 15px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 12px;
  }
}

.rp-kb-tag {
  display: inline-block;
  margin-left: 4px;
  padding: 1px 7px;
  border-radius: 999px;
  background: #f3ecff;
  color: #6d3bd4;
  font-size: 11px;
  font-weight: 600;
}

.rp-kb-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rp-kb-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border: 1px solid #eeeaf6;
  border-radius: 8px;
}

.rp-kb-main {
  flex: 1;
  min-width: 0;
}

.rp-kb-name {
  font-size: 13px;
  font-weight: 600;
}

.rp-kb-desc {
  margin-top: 2px;
  color: #8a8498;
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rp-lore-hint {
  margin-top: 14px;
  padding: 14px 18px;
  background: #fff;
  border: 1px dashed #ddd6ea;
  border-radius: 12px;
  color: #8a8498;
  font-size: 12px;
}
</style>
