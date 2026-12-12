<template>
  <div v-if="files.length" class="chips">
    <span v-for="(file, index) in files" :key="file.name + file.size" class="chip">
      <span class="icon">{{ icon(file) }}</span>
      <span class="name">{{ file.name }}</span>
      <span class="size">{{ formatSize(file.size) }}</span>
      <button class="remove" title="移除文件" @click="$emit('remove', index)">×</button>
    </span>
  </div>
</template>

<script setup lang="ts">
defineProps<{ files: File[] }>()
defineEmits<{ (e: 'remove', index: number): void }>()

/** 文件图标。 */
function icon(file: File): string {
  return file.type === 'application/pdf' || file.name.endsWith('.pdf') ? '📄' : '📝'
}

/** 文件大小。 */
function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}
</script>

<style scoped lang="less">
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 8px 12px 0;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  padding: 3px 9px;
  border: 1px solid #dcd8ff;
  border-radius: 999px;
  background: #eef0ff;
  color: #3f3a72;
  font-size: 12px;
}

.name {
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.size {
  color: #7c7aa8;
  font-size: 11px;
}

.remove {
  border: 0;
  background: transparent;
  color: #7c6fd6;
  font-size: 14px;
  line-height: 1;
  cursor: pointer;

  &:hover {
    color: #cf222e;
  }
}
</style>
