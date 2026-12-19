<template>
  <section class="rp-lorebook">
    <div class="rp-lorebook-head">
      <div>
        <h3>世界书 <span class="rp-lore-tag">关键词触发</span></h3>
        <p>命中关键词的条目才注入；按优先级取最多 4 条 / 3000 字。未命中不注入。</p>
      </div>
      <el-button type="primary" plain size="small" @click="openCreate">新增条目</el-button>
    </div>

    <el-empty v-if="!loading && entries.length === 0" description="还没有世界书条目；用关键词给角色补充世界设定">
      <el-button type="primary" size="small" @click="openCreate">新增第一条</el-button>
    </el-empty>

    <el-table v-else v-loading="loading" :data="entries" size="small" border>
      <el-table-column label="启用" width="64" align="center">
        <template #default="{ row }">
          <el-switch :model-value="row.enabled" @change="toggle(row, $event)" />
        </template>
      </el-table-column>
      <el-table-column label="关键词" min-width="140">
        <template #default="{ row }">
          <el-tag v-for="key in row.keys" :key="key" size="small" effect="plain" class="rp-key-tag">
            {{ key }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="内容" min-width="220">
        <template #default="{ row }">
          <span class="rp-lore-content">{{ row.content }}</span>
        </template>
      </el-table-column>
      <el-table-column label="优先级" width="76" align="center">
        <template #default="{ row }">{{ row.priority }}</template>
      </el-table-column>
      <el-table-column label="位置" width="86" align="center">
        <template #default="{ row }">
          {{ row.position === 'BEFORE_ROLE' ? '角色前' : '角色后' }}
        </template>
      </el-table-column>
      <el-table-column label="篇章" width="110" align="center">
        <template #default="{ row }">
          <el-tag size="small" effect="plain" :type="row.arc === 'ALL' ? 'info' : 'primary'">
            {{ row.arc === 'ALL' || !row.arc ? '通用' : row.arc }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120" align="center">
        <template #default="{ row }">
          <el-button text type="primary" size="small" @click="openEdit(row)">编辑</el-button>
          <el-button text type="danger" size="small" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑世界书条目' : '新增世界书条目'"
      width="560px"
      destroy-on-close
    >
      <el-form label-position="top">
        <el-form-item label="关键词 *（逗号分隔，1–20 个）">
          <el-input v-model="keysText" placeholder="例如：月刃, 银月" maxlength="400" />
        </el-form-item>
        <el-form-item label="内容 *（1–2000 字）">
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="4"
            maxlength="2000"
            show-word-limit
            placeholder="命中关键词时注入的设定正文。"
          />
        </el-form-item>
        <div class="rp-lore-dialog-row">
          <el-form-item label="优先级（0–1000，越大越先）">
            <el-input-number v-model="form.priority" :min="0" :max="1000" :step="10" />
          </el-form-item>
          <el-form-item label="注入位置">
            <el-select v-model="form.position" style="width: 150px">
              <el-option label="角色前" value="BEFORE_ROLE" />
              <el-option label="角色后" value="AFTER_ROLE" />
            </el-select>
          </el-form-item>
          <el-form-item label="启用">
            <el-switch v-model="form.enabled" />
          </el-form-item>
          <el-form-item label="生效篇章">
            <el-select
              v-model="form.arc"
              filterable
              allow-create
              default-first-option
              placeholder="ALL 或篇章标识"
              style="width: 160px"
            >
              <el-option v-for="opt in arcOptions" :key="opt" :label="arcLabel(opt)" :value="opt" />
            </el-select>
          </el-form-item>
        </div>
        <div class="rp-lore-arc-hint">
          仅当前会话篇章 + ALL 的条目会参与触发；新增默认取角色当前篇章。ALL 表示所有篇章通用。
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存条目</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type {
  RoleplayLorebookEntry,
  RoleplayLorebookEntryRequest,
} from '@/apps/roleplay/types'

const props = defineProps<{ characterId: string; characterArc?: string }>()

const entries = ref<RoleplayLorebookEntry[]>([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editingId = ref('')
const keysText = ref('')
const form = reactive({
  content: '',
  priority: 100,
  position: 'AFTER_ROLE',
  enabled: true,
  arc: 'ALL',
})

/** 篇章选项：ALL + 角色当前篇章 + 已有条目篇章；支持输入新篇章。 */
const arcOptions = computed(() => {
  const set = new Set<string>(['ALL', props.characterArc || 'ALL'])
  for (const entry of entries.value) {
    set.add(entry.arc || 'ALL')
  }
  return Array.from(set)
})

/** 篇章展示文案。 */
function arcLabel(arc: string) {
  return !arc || arc === 'ALL' ? 'ALL（通用）' : arc
}

/** 新增条目默认篇章：角色当前篇章非 ALL 时取当前篇章，否则 ALL。 */
function defaultArc() {
  return props.characterArc && props.characterArc !== 'ALL' ? props.characterArc : 'ALL'
}

/** 加载世界书列表。 */
async function load() {
  if (!props.characterId) return
  loading.value = true
  try {
    entries.value = await roleplayApi.listLorebook(props.characterId)
  } catch {
    // 错误提示由 HTTP 拦截器统一处理
  } finally {
    loading.value = false
  }
}

/** 打开新增弹窗。 */
function openCreate() {
  editingId.value = ''
  keysText.value = ''
  form.content = ''
  form.priority = 100
  form.position = 'AFTER_ROLE'
  form.enabled = true
  form.arc = defaultArc()
  dialogVisible.value = true
}

/** 打开编辑弹窗。 */
function openEdit(row: RoleplayLorebookEntry) {
  editingId.value = row.id
  keysText.value = row.keys.join(', ')
  form.content = row.content
  form.priority = row.priority
  form.position = row.position
  form.enabled = row.enabled
  form.arc = row.arc || 'ALL'
  dialogVisible.value = true
}

/** 解析关键词：中英文逗号/换行分隔、去重、去空。 */
function parseKeys(): string[] {
  const seen = new Set<string>()
  const keys: string[] = []
  for (const raw of keysText.value.split(/[,，\n]/)) {
    const key = raw.trim()
    if (key && !seen.has(key)) {
      seen.add(key)
      keys.push(key)
    }
  }
  return keys
}

/** 组装请求体。 */
function buildPayload(enabledOverride?: boolean): RoleplayLorebookEntryRequest {
  return {
    keys: parseKeys(),
    content: form.content.trim(),
    priority: form.priority,
    position: form.position,
    enabled: enabledOverride ?? form.enabled,
    arc: form.arc || 'ALL',
  }
}

/** 保存新增/编辑。 */
async function save() {
  const payload = buildPayload()
  if (payload.keys.length === 0) {
    ElMessage.warning('至少填写一个关键词')
    return
  }
  if (!payload.content) {
    ElMessage.warning('条目内容不能为空')
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await roleplayApi.updateLorebook(editingId.value, payload)
    } else {
      await roleplayApi.createLorebook(props.characterId, payload)
    }
    ElMessage.success('世界书条目已保存')
    dialogVisible.value = false
    await load()
  } catch {
    // 错误提示由 HTTP 拦截器统一处理（422 内容 guard 等）
  } finally {
    saving.value = false
  }
}

/** 启用/禁用条目。 */
async function toggle(row: RoleplayLorebookEntry, checked: boolean | string | number) {
  const payload: RoleplayLorebookEntryRequest = {
    keys: row.keys,
    content: row.content,
    priority: row.priority,
    position: row.position,
    enabled: Boolean(checked),
    arc: row.arc || 'ALL',
  }
  try {
    await roleplayApi.updateLorebook(row.id, payload)
    row.enabled = Boolean(checked)
  } catch {
    // 保持原状态
  }
}

/** 删除条目。 */
async function remove(row: RoleplayLorebookEntry) {
  try {
    await ElMessageBox.confirm(`删除世界书条目「${row.keys.join('、')}」？`, '删除条目', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
    await roleplayApi.deleteLorebook(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 用户取消或失败
  }
}

onMounted(load)
</script>

<style scoped lang="less">
.rp-lorebook {
  margin-top: 14px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 16px 18px;
}

.rp-lorebook-head {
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

.rp-lore-tag {
  display: inline-block;
  margin-left: 4px;
  padding: 1px 7px;
  border-radius: 999px;
  background: #f3ecff;
  color: #6d3bd4;
  font-size: 11px;
  font-weight: 600;
}

.rp-key-tag {
  margin: 2px 4px 2px 0;
}

.rp-lore-content {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  color: #4d475a;
  font-size: 12px;
  line-height: 1.5;
}

.rp-lore-dialog-row {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  align-items: flex-start;
}

.rp-lore-arc-hint {
  color: #8a8498;
  font-size: 12px;
  line-height: 1.5;
}
</style>
