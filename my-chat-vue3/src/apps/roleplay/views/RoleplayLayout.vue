<template>
  <div class="roleplay-layout">
    <header class="rp-header">
      <div class="rp-header-left">
        <span class="rp-page-title">{{ currentPage.title }}</span>
      </div>
      <div class="rp-header-center">
        <el-breadcrumb separator="/">
          <el-breadcrumb-item v-for="(crumb, index) in currentPage.trail" :key="crumb">
            <span
              v-if="index < currentPage.trail.length - 1"
              class="rp-crumb-link"
              @click="goLibrary"
            >
              {{ crumb }}
            </span>
            <span v-else class="rp-crumb-current">{{ crumb }}</span>
          </el-breadcrumb-item>
        </el-breadcrumb>
      </div>
      <div class="rp-header-right">
        <el-button text @click="goLibrary">角色库</el-button>
        <el-button text @click="goLobby">返回大厅</el-button>
      </div>
    </header>
    <main class="rp-main">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()

/** 各角色扮演页面的主题与面包屑；面包屑末项为当前页。 */
const PAGE_META: Record<string, { title: string; trail: string[] }> = {
  'app-roleplay-library': { title: '角色库', trail: ['角色扮演', '角色库'] },
  'app-roleplay-new': { title: '新建角色', trail: ['角色扮演', '角色库', '新建角色'] },
  'app-roleplay-creation': { title: '从资料创建', trail: ['角色扮演', '角色库', '从资料创建'] },
  'app-roleplay-workspace': {
    title: '整本/目录一键生成',
    trail: ['角色扮演', '角色库', '整本/目录一键生成'],
  },
  'app-roleplay-character': { title: '角色详情', trail: ['角色扮演', '角色库', '角色详情'] },
  'app-roleplay-edit': { title: '角色编辑', trail: ['角色扮演', '角色库', '角色编辑'] },
  'app-roleplay-session': { title: '角色会话', trail: ['角色扮演', '角色库', '角色会话'] },
  'app-roleplay-review': { title: '复盘', trail: ['角色扮演', '角色库', '复盘'] },
}

const currentPage = computed(() =>
  PAGE_META[String(route.name)] || { title: '角色扮演', trail: ['角色扮演'] })

/** 返回功能大厅。 */
function goLobby() {
  router.push({ name: 'lobby' })
}

/** 返回角色库。 */
function goLibrary() {
  router.push({ name: 'app-roleplay-library' })
}
</script>

<style scoped lang="less">
.roleplay-layout {
  display: flex;
  flex-direction: column;
  height: 100dvh;
  overflow: hidden;
  background: #f6f4fb;
  color: #1f2430;
}

.rp-header {
  flex-shrink: 0;
  height: 56px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: 16px;
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid #e8e4f1;
}

.rp-header-left {
  display: flex;
  align-items: center;
  min-width: 0;
}

.rp-page-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  overflow: hidden;
  color: #3d2a6c;
  font-size: 15px;
  font-weight: 700;
  text-overflow: ellipsis;
  white-space: nowrap;

  &::before {
    content: '';
    flex-shrink: 0;
    width: 4px;
    height: 16px;
    background: #9d48ff;
    border-radius: 2px;
  }
}

.rp-header-center {
  min-width: 0;

  :deep(.el-breadcrumb__inner) {
    color: #a19aad;
    font-size: 12px;
    font-weight: 400;
  }

  :deep(.el-breadcrumb__separator) {
    color: #c9c2d6;
    font-weight: 400;
  }
}

.rp-crumb-link {
  color: #8a8498;
  font-size: 12px;
  cursor: pointer;

  &:hover {
    color: #6d3bd4;
  }
}

.rp-crumb-current {
  color: #4b4458;
  font-size: 12px;
  font-weight: 600;
}

.rp-header-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  min-width: 0;
}

.rp-main {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

@media (max-width: 760px) {
  .rp-header {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .rp-header-center {
    display: none;
  }
}
</style>
