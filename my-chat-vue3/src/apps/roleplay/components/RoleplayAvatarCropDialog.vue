<template>
  <el-dialog
    :model-value="visible"
    title="裁剪头像"
    width="540px"
    destroy-on-close
    :close-on-click-modal="false"
    @update:model-value="emit('update:visible', $event)"
  >
    <div class="rp-crop">
      <div
        class="rp-crop-viewport"
        :class="{ dragging }"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="endDrag"
        @pointercancel="endDrag"
        @wheel.prevent="onWheel"
      >
        <img
          ref="imageEl"
          class="rp-crop-image"
          :src="source"
          :style="imageStyle"
          alt="待裁剪图片"
          draggable="false"
          @load="onImageLoad"
        />
        <div class="rp-crop-grid" />
        <div v-if="!ready" class="rp-crop-loading">图片加载中…</div>
      </div>
      <div class="rp-crop-side">
        <div class="rp-crop-preview-wrap">
          <span>预览</span>
          <div class="rp-crop-preview">
            <canvas ref="previewCanvas" width="64" height="64" />
          </div>
        </div>
        <div class="rp-crop-zoom">
          <div class="rp-crop-zoom-head">
            <span>缩放</span>
            <span>{{ zoom.toFixed(1) }}x</span>
          </div>
          <el-slider
            :model-value="zoom"
            :min="1"
            :max="3"
            :step="0.01"
            :show-tooltip="false"
            @input="onZoomInput"
          />
          <el-button size="small" text @click="resetCrop">重置位置</el-button>
        </div>
        <p class="rp-crop-hint">拖动图片调整位置，滚轮或滑块缩放；裁剪窗口固定 1:1，确认后输出 192×192 头像。</p>
      </div>
    </div>
    <template #footer>
      <el-button @click="emit('update:visible', false)">取消</el-button>
      <el-button type="primary" :disabled="!ready" @click="confirmCrop">确认裁剪</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { cropAvatarDataUrl } from '@/apps/roleplay/utils/avatar'

const props = defineProps<{
  visible: boolean
  source: string
}>()
const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'confirm', dataUrl: string): void
}>()

const VIEWPORT = 320
const imageEl = ref<HTMLImageElement | null>(null)
const previewCanvas = ref<HTMLCanvasElement | null>(null)
const imageWidth = ref(0)
const imageHeight = ref(0)
const coverScale = ref(1)
const zoom = ref(1)
const offset = reactive({ x: 0, y: 0 })
const dragging = ref(false)
const ready = computed(() => imageWidth.value > 0 && imageHeight.value > 0)

let dragState: {
  pointerId: number
  startX: number
  startY: number
  originX: number
  originY: number
} | null = null

const imageStyle = computed(() => {
  const scale = coverScale.value * zoom.value
  return {
    width: `${imageWidth.value * scale}px`,
    height: `${imageHeight.value * scale}px`,
    left: `${offset.x}px`,
    top: `${offset.y}px`,
    opacity: ready.value ? 1 : 0,
  }
})

/** 重置裁剪状态；每次打开/换图后等图片加载再初始化。 */
function resetState() {
  imageWidth.value = 0
  imageHeight.value = 0
  coverScale.value = 1
  zoom.value = 1
  offset.x = 0
  offset.y = 0
  dragging.value = false
  dragState = null
}

/** 图片加载完成：按 cover 方式铺满 1:1 窗口并居中。 */
function onImageLoad() {
  const image = imageEl.value
  if (!image) return
  const width = image.naturalWidth
  const height = image.naturalHeight
  if (!width || !height) return
  imageWidth.value = width
  imageHeight.value = height
  coverScale.value = Math.max(VIEWPORT / width, VIEWPORT / height)
  zoom.value = 1
  centerImage()
  nextTick(updatePreview)
}

/** 居中当前图片。 */
function centerImage() {
  const scale = coverScale.value * zoom.value
  offset.x = (VIEWPORT - imageWidth.value * scale) / 2
  offset.y = (VIEWPORT - imageHeight.value * scale) / 2
  clampOffsets()
}

/** 约束图片始终覆盖 1:1 裁剪窗口，避免露底。 */
function clampOffsets() {
  const scale = coverScale.value * zoom.value
  const displayWidth = imageWidth.value * scale
  const displayHeight = imageHeight.value * scale
  offset.x = Math.min(0, Math.max(VIEWPORT - displayWidth, offset.x))
  offset.y = Math.min(0, Math.max(VIEWPORT - displayHeight, offset.y))
}

/** 以窗口中心为锚点缩放并重新夹取偏移。 */
function setZoom(next: number) {
  const clamped = Math.min(3, Math.max(1, next))
  if (!ready.value) {
    zoom.value = clamped
    return
  }
  const oldScale = coverScale.value * zoom.value
  const centerImageX = (VIEWPORT / 2 - offset.x) / oldScale
  const centerImageY = (VIEWPORT / 2 - offset.y) / oldScale
  zoom.value = clamped
  const newScale = coverScale.value * zoom.value
  offset.x = VIEWPORT / 2 - centerImageX * newScale
  offset.y = VIEWPORT / 2 - centerImageY * newScale
  clampOffsets()
  updatePreview()
}

/** 滑块缩放。 */
function onZoomInput(value: number | number[]) {
  setZoom(Array.isArray(value) ? value[0] : value)
}

/** 滚轮缩放。 */
function onWheel(event: WheelEvent) {
  setZoom(zoom.value + (event.deltaY < 0 ? 0.08 : -0.08))
}

/** 开始拖动图片。 */
function onPointerDown(event: PointerEvent) {
  if (!ready.value) return
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const target = event.currentTarget as HTMLElement
  target.setPointerCapture?.(event.pointerId)
  dragging.value = true
  dragState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originX: offset.x,
    originY: offset.y,
  }
}

/** 拖动更新图片偏移。 */
function onPointerMove(event: PointerEvent) {
  if (!dragState || event.pointerId !== dragState.pointerId) return
  offset.x = dragState.originX + (event.clientX - dragState.startX)
  offset.y = dragState.originY + (event.clientY - dragState.startY)
  clampOffsets()
  updatePreview()
}

/** 结束拖动。 */
function endDrag(event: PointerEvent) {
  if (!dragState) return
  const target = event.currentTarget as HTMLElement
  if (target.hasPointerCapture?.(event.pointerId)) {
    target.releasePointerCapture(event.pointerId)
  }
  dragState = null
  dragging.value = false
}

/** 重置为居中 1x。 */
function resetCrop() {
  if (!ready.value) return
  zoom.value = 1
  centerImage()
  updatePreview()
}

/** 当前窗口对应的原图裁剪区域（源码素坐标）。 */
function currentCrop() {
  const scale = coverScale.value * zoom.value
  const sw = VIEWPORT / scale
  const sh = VIEWPORT / scale
  return {
    sx: Math.max(0, -offset.x / scale),
    sy: Math.max(0, -offset.y / scale),
    sw,
    sh,
  }
}

/** 同步圆形预览。 */
function updatePreview() {
  const image = imageEl.value
  const canvas = previewCanvas.value
  if (!image || !canvas || !ready.value) return
  const context = canvas.getContext('2d')
  if (!context) return
  const crop = currentCrop()
  context.clearRect(0, 0, canvas.width, canvas.height)
  context.imageSmoothingEnabled = true
  context.imageSmoothingQuality = 'high'
  context.drawImage(image, crop.sx, crop.sy, crop.sw, crop.sh, 0, 0, canvas.width, canvas.height)
}

/** 确认裁剪并回传压缩后的头像 data URL。 */
function confirmCrop() {
  const image = imageEl.value
  if (!image || !ready.value) return
  try {
    const crop = currentCrop()
    emit('confirm', cropAvatarDataUrl(image, crop.sx, crop.sy, crop.sw, crop.sh))
  } catch (error) {
    ElMessage.error((error as Error)?.message || '裁剪失败，请重试')
  }
}

watch(() => props.visible, (visible) => {
  if (visible) resetState()
})
watch(() => props.source, () => {
  if (props.visible) resetState()
})
</script>

<style scoped lang="less">
.rp-crop {
  display: flex;
  align-items: flex-start;
  justify-content: center;
  gap: 20px;
  flex-wrap: wrap;
}

.rp-crop-viewport {
  position: relative;
  flex-shrink: 0;
  width: 320px;
  height: 320px;
  overflow: hidden;
  background: #17151f;
  border-radius: 8px;
  cursor: grab;
  touch-action: none;
  user-select: none;

  &.dragging {
    cursor: grabbing;
  }
}

.rp-crop-image {
  position: absolute;
  max-width: none;
  pointer-events: none;
  user-select: none;
}

.rp-crop-grid {
  position: absolute;
  inset: 0;
  pointer-events: none;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, .35);
  background-image:
    linear-gradient(to right, transparent 33.2%, rgba(255, 255, 255, .18) 33.2%,
      rgba(255, 255, 255, .18) 33.4%, transparent 33.4%, transparent 66.6%,
      rgba(255, 255, 255, .18) 66.6%, rgba(255, 255, 255, .18) 66.8%, transparent 66.8%),
    linear-gradient(to bottom, transparent 33.2%, rgba(255, 255, 255, .18) 33.2%,
      rgba(255, 255, 255, .18) 33.4%, transparent 33.4%, transparent 66.6%,
      rgba(255, 255, 255, .18) 66.6%, rgba(255, 255, 255, .18) 66.8%, transparent 66.8%);
}

.rp-crop-loading {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #c9c2d6;
  font-size: 12px;
}

.rp-crop-side {
  width: 142px;
  min-width: 0;
}

.rp-crop-preview-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  color: #8a8498;
  font-size: 12px;
}

.rp-crop-preview {
  width: 72px;
  height: 72px;
  overflow: hidden;
  background: #f2edfa;
  border: 1px solid #e6dcf7;
  border-radius: 50%;

  canvas {
    width: 100%;
    height: 100%;
    display: block;
  }
}

.rp-crop-zoom-head {
  display: flex;
  justify-content: space-between;
  color: #8a8498;
  font-size: 12px;
  margin-bottom: 6px;
}

.rp-crop-zoom {
  :deep(.el-slider) {
    margin: 0 6px;
  }
}

.rp-crop-hint {
  margin: 10px 0 0;
  color: #8a8498;
  font-size: 12px;
  line-height: 1.6;
}

@media (max-width: 560px) {
  .rp-crop-side {
    width: 100%;
  }
}
</style>
