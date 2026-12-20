<template>
  <div class="rp-library">
    <div class="rp-toolbar">
      <div>
        <h2>角色库</h2>
        <p>内置模板可以直接复制；也可以手写角色卡，或上传资料让 AI 抽取草稿。</p>
      </div>
      <div class="rp-toolbar-actions">
        <el-input
          v-model="keyword"
          placeholder="搜索角色名 / 简介"
          clearable
          style="width: 220px"
          @keyup.enter="load"
          @clear="load"
        />
        <el-button type="primary" @click="createFromWorkspace">整本/目录一键生成</el-button>
        <el-button @click="createFromMaterial">从资料创建</el-button>
        <el-button type="primary" @click="createNew">新建角色</el-button>
      </div>
    </div>

    <section v-loading="loading" class="rp-section">
      <div class="rp-section-title">
        <span>我的角色</span>
        <el-tag size="small" type="info">{{ cards.length }}</el-tag>
      </div>
      <el-empty v-if="!loading && cards.length === 0" description="还没有角色，先建一个或复制模板" />
      <div v-else class="rp-grid">
        <article
          v-for="card in cards"
          :key="card.id"
          class="rp-card"
          @click="openCharacter(card.id)"
        >
          <div class="rp-avatar">
            <img v-if="card.avatarUrl" :src="card.avatarUrl" alt="" />
            <template v-else>{{ card.name.slice(0, 1) }}</template>
          </div>
          <div class="rp-card-body">
            <div class="rp-card-name">{{ card.name }}</div>
            <div class="rp-card-tagline">{{ card.tagline || card.summary }}</div>
            <div class="rp-tags">
              <el-tag v-for="tag in card.tags" :key="tag" size="small" effect="plain">{{ tag }}</el-tag>
            </div>
          </div>
          <div class="rp-card-meta">
            <span>v{{ card.cardVersion }}</span>
            <span>{{ card.source === 'TEMPLATE' ? '模板' : '我的' }}</span>
          </div>
        </article>
      </div>
    </section>

    <section class="rp-section">
      <div class="rp-section-title">
        <span>内置模板</span>
        <el-tag size="small" type="success">{{ templates.length }}</el-tag>
      </div>
      <div class="rp-grid">
        <article v-for="card in templates" :key="card.id" class="rp-card template">
          <div class="rp-avatar">
            <img v-if="card.avatarUrl" :src="card.avatarUrl" alt="" />
            <template v-else>{{ card.name.slice(0, 1) }}</template>
          </div>
          <div class="rp-card-body">
            <div class="rp-card-name">{{ card.name }}</div>
            <div class="rp-card-tagline">{{ card.tagline }}</div>
            <div class="rp-tags">
              <el-tag v-for="tag in card.tags" :key="tag" size="small" effect="plain">{{ tag }}</el-tag>
            </div>
          </div>
          <el-button size="small" type="primary" plain @click.stop="copyTemplate(card)">
            以此创建
          </el-button>
        </article>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { roleplayApi } from '@/apps/roleplay/api'
import type { RoleplayCard } from '@/apps/roleplay/types'

const router = useRouter()
const cards = ref<RoleplayCard[]>([])
const templates = ref<RoleplayCard[]>([])
const keyword = ref('')
const loading = ref(false)

/** 加载角色库与模板。 */
async function load() {
  loading.value = true
  try {
    const [my, builtin] = await Promise.all([
      roleplayApi.listCharacters(keyword.value || undefined),
      roleplayApi.templates(),
    ])
    cards.value = my
    templates.value = builtin
  } catch (error) {
    ElMessage.error((error as Error).message)
  } finally {
    loading.value = false
  }
}

/** 新建角色。 */
function createNew() {
  router.push({ name: 'app-roleplay-new' })
}

/** 从资料创建角色（创作工作台）。 */
function createFromMaterial() {
  router.push({ name: 'app-roleplay-creation' })
}

/** 整本/目录一键生成角色（P1 工作区导入）。 */
function createFromWorkspace() {
  router.push({ name: 'app-roleplay-workspace' })
}

/** 打开角色详情。 */
function openCharacter(id: string) {
  router.push({ name: 'app-roleplay-character', params: { characterId: id } })
}

/** 复制模板。 */
async function copyTemplate(card: RoleplayCard) {
  try {
    const created = await roleplayApi.copyTemplate(card.builtinKey ?? '')
    ElMessage.success('已复制到我的角色')
    router.push({ name: 'app-roleplay-character', params: { characterId: created.id } })
  } catch (error) {
    ElMessage.error((error as Error).message)
  }
}

onMounted(load)
</script>

<style scoped lang="less">
.rp-library {
  max-width: 1120px;
  margin: 0 auto;
  padding: 24px 24px 48px;
}

.rp-toolbar {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;

  h2 {
    margin: 0 0 6px;
    font-size: 22px;
  }

  p {
    margin: 0;
    color: #8a8498;
    font-size: 13px;
  }
}

.rp-toolbar-actions {
  display: flex;
  gap: 10px;
}

.rp-section {
  margin-bottom: 28px;
}

.rp-section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  font-weight: 700;
  font-size: 15px;
}

.rp-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}

.rp-card {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  padding: 14px;
  background: #fff;
  border: 1px solid #e8e4f1;
  border-radius: 12px;
  cursor: pointer;
  transition: border-color .2s, transform .2s;

  &:hover {
    border-color: #b79aee;
    transform: translateY(-1px);
  }

  &.template {
    cursor: default;
    align-items: center;
  }
}

.rp-avatar {
  flex-shrink: 0;
  width: 44px;
  height: 44px;
  overflow: hidden;
  border-radius: 50%;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  color: #fff;
  font-weight: 700;
  font-size: 18px;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.rp-card-body {
  min-width: 0;
  flex: 1;
}

.rp-card-name {
  font-weight: 700;
  font-size: 15px;
  margin-bottom: 4px;
}

.rp-card-tagline {
  color: #6b6578;
  font-size: 12px;
  line-height: 1.5;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.rp-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 8px;
}

.rp-card-meta {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  color: #a19aad;
  font-size: 11px;
}
</style>
