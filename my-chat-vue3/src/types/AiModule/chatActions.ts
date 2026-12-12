import type { Component } from 'vue'

/** 消息底部操作（复制/引用/重试等）配置项；新增操作只加配置。 */
export interface MessageAction {
  id: string
  title: string
  icon?: Component
  disabled?: boolean
}

/** 输入区工具栏操作配置项；新增按钮只加配置。 */
export interface ComposerAction {
  id: string
  title: string
  icon?: string
  disabled?: boolean
}
