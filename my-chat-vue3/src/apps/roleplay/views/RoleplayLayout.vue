<template>
  <div class="roleplay-layout">
    <header class="rp-header">
      <div class="rp-header-left">
        <el-button text @click="goLobby">← 大厅</el-button>
        <span class="rp-brand">角色扮演</span>
        <span class="rp-sub">选一个角色，进入一段可以复盘的情景</span>
      </div>
      <div class="rp-header-right">
        <el-button text @click="goLibrary">角色库</el-button>
      </div>
    </header>
    <main class="rp-main">
      <router-view />
    </main>
  </div>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()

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
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 18px;
  background: #fff;
  border-bottom: 1px solid #e8e4f1;
}

.rp-header-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.rp-brand {
  font-size: 16px;
  font-weight: 700;
  color: #6d3bd4;
}

.rp-sub {
  font-size: 12px;
  color: #8a8498;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.rp-main {
  flex: 1;
  min-height: 0;
  overflow: auto;
}
</style>
