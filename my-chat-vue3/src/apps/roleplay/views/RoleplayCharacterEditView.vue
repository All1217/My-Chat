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

    <el-form label-position="top" class="rp-form">
      <div class="rp-form-grid">
        <el-form-item label="角色名 *">
          <el-input v-model="form.name" maxlength="100" show-word-limit placeholder="例如：林小满" />
        </el-form-item>
        <el-form-item label="一句话简介">
          <el-input v-model="form.tagline" maxlength="200" placeholder="例如：坐在你旁边的同学，话不多但很会接话" />
        </el-form-item>
      </div>

      <el-form-item label="人设 *">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="5"
          maxlength="4000"
          show-word-limit
          placeholder="身份、年龄、外貌、说话方式、在意什么、不知道什么……"
        />
      </el-form-item>

      <div class="rp-form-grid">
        <el-form-item label="性格">
          <el-input v-model="form.personality" type="textarea" :rows="3" maxlength="1000" placeholder="安静、敏锐、嘴硬心软" />
        </el-form-item>
        <el-form-item label="初始场景">
          <el-input v-model="form.scenario" type="textarea" :rows="3" maxlength="1500" placeholder="晚自习前的教室，窗外在下小雨。" />
        </el-form-item>
      </div>

      <el-form-item label="开场白 *">
        <el-input
          v-model="form.firstMessage"
          type="textarea"
          :rows="4"
          maxlength="2000"
          show-word-limit
          placeholder="角色说的第一句话；用动作描写与台词定下语气。"
        />
      </el-form-item>

      <el-form-item label="示例对话">
        <el-input
          v-model="form.exampleDialogue"
          type="textarea"
          :rows="5"
          maxlength="4000"
          placeholder="用 {{user}} / {{char}} 标注说话人，帮助模型学习角色语气。"
        />
      </el-form-item>

      <el-form-item label="角色系统指令">
        <el-input
          v-model="form.systemPrompt"
          type="textarea"
          :rows="3"
          maxlength="2000"
          placeholder="例如：保持学生身份与说话节奏；不主动示好、不说教、不长篇分析。"
        />
      </el-form-item>

      <el-form-item label="标签">
        <el-input v-model="tagsText" placeholder="用逗号分隔，例如：日常, 校园, 治愈" />
      </el-form-item>
    </el-form>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type { RoleplayCardRequest } from '@/apps/roleplay/types'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const saving = ref(false)
const tagsText = ref('')

const isNew = computed(() => route.name === 'app-roleplay-new')
const characterId = computed(() => String(route.params.characterId || ''))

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
})

/** 编辑时回填。 */
async function load() {
  if (isNew.value) return
  loading.value = true
  try {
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
    tagsText.value = (card.tags ?? []).join(', ')
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 保存并回到角色详情。 */
async function save() {
  form.tags = tagsText.value
    .split(/[,，]/)
    .map(tag => tag.trim())
    .filter(Boolean)
  if (!form.name.trim() || !form.description.trim() || !form.firstMessage.trim()) {
    ElMessage.warning('角色名、人设、开场白为必填')
    return
  }
  saving.value = true
  try {
    const saved = isNew.value
      ? await roleplayApi.createCharacter(form)
      : await roleplayApi.updateCharacter(characterId.value, form)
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

.rp-form {
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  padding: 18px;
}

.rp-form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

@media (max-width: 720px) {
  .rp-form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
