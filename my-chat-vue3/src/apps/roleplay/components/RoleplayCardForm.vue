<template>
  <el-form label-position="top" class="rp-form">
    <div class="rp-avatar-editor">
      <div class="rp-avatar-preview">
        <img v-if="form.avatarUrl" :src="form.avatarUrl" alt="角色头像" />
        <span v-else>{{ avatarInitial }}</span>
      </div>
      <div class="rp-avatar-meta">
        <div class="rp-avatar-actions">
          <el-button size="small" @click="pickAvatar">上传头像</el-button>
          <el-button v-if="form.avatarUrl" size="small" text @click="removeAvatar">移除</el-button>
          <input
            ref="fileInput"
            class="rp-avatar-input"
            type="file"
            accept="image/png,image/jpeg,image/webp"
            @change="onAvatarChange"
          />
        </div>
        <p>支持 PNG / JPG / WebP，≤5MB；选择后可拖动/缩放，在 1:1 窗口裁剪为 192×192 头像。</p>
      </div>
    </div>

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
  <RoleplayAvatarCropDialog
    :visible="cropVisible"
    :source="cropSource"
    @update:visible="cropVisible = $event"
    @confirm="onAvatarCropped"
  />
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import RoleplayAvatarCropDialog from '@/apps/roleplay/components/RoleplayAvatarCropDialog.vue'
import { readAvatarSource } from '@/apps/roleplay/utils/avatar'
import type { RoleplayCardRequest } from '@/apps/roleplay/types'

const form = defineModel<RoleplayCardRequest>({ required: true })
const fileInput = ref<HTMLInputElement | null>(null)
const cropVisible = ref(false)
const cropSource = ref('')
const avatarInitial = computed(() => form.value.name?.trim().slice(0, 1) || '角')

/** 打开系统文件选择器。 */
function pickAvatar() {
  fileInput.value?.click()
}

/** 选择图片后打开 1:1 裁剪弹窗；确认后才写回角色卡。 */
async function onAvatarChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  try {
    cropSource.value = await readAvatarSource(file)
    cropVisible.value = true
  } catch (error) {
    ElMessage.error((error as Error)?.message || '读取图片失败')
  }
}

/** 裁剪确认：写回压缩后的头像；保存角色时随表单提交。 */
function onAvatarCropped(dataUrl: string) {
  form.value.avatarUrl = dataUrl
  cropVisible.value = false
  ElMessage.success('头像已更新，保存角色后生效')
}

/** 清除头像，恢复文字首字占位。 */
function removeAvatar() {
  form.value.avatarUrl = null
}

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

.rp-avatar-editor {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 16px;
  padding-bottom: 14px;
  border-bottom: 1px solid #f0ebf8;
}

.rp-avatar-preview {
  flex-shrink: 0;
  width: 64px;
  height: 64px;
  overflow: hidden;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #9d48ff, #6f8cff);
  border-radius: 50%;
  color: #fff;
  font-size: 24px;
  font-weight: 700;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
}

.rp-avatar-meta {
  min-width: 0;

  p {
    margin: 6px 0 0;
    color: #8a8498;
    font-size: 12px;
    line-height: 1.6;
  }
}

.rp-avatar-actions {
  display: flex;
  align-items: center;
  gap: 6px;

  :deep(.el-button + .el-button) {
    margin-left: 0;
  }
}

.rp-avatar-input {
  display: none;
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
