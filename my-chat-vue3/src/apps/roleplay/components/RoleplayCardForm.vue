<template>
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
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { RoleplayCardRequest } from '@/apps/roleplay/types'

const form = defineModel<RoleplayCardRequest>({ required: true })

/** 标签输入框与 tags 数组互转；逗号/中文逗号分隔。 */
const tagsText = computed({
  get: () => (form.value.tags ?? []).join(', '),
  set: (value: string) => {
    form.value.tags = value
      .split(/[,，]/)
      .map(tag => tag.trim())
      .filter(Boolean)
  },
})
</script>

<style scoped lang="less">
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
