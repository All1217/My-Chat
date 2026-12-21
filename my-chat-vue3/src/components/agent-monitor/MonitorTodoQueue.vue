<template>
  <section class="todo-panel">
    <header>
      <div class="todo-head">
        <h3>待我处理</h3>
        <el-tag v-if="todos.length" size="small" type="warning" effect="plain">{{ totalCount }} 项</el-tag>
        <span class="todo-hint">点击跳转到对应页签 / 模块</span>
      </div>
    </header>
    <div v-if="!todos.length" class="empty">暂无待办：没有待复核评估、未关事故、评估失败或预算告警。</div>
    <div v-else class="todo-list">
      <button
        v-for="todo in todos"
        :key="`${todo.type}-${todo.target}`"
        type="button"
        class="todo-item"
        :class="todoTone(todo)"
        :title="todoTip(todo)"
        @click="emit('select', todo)"
      >
        <span class="todo-label">{{ todo.label }}</span>
        <span class="todo-count">{{ todo.count }}</span>
        <span v-if="todo.oldestHours !== null && todo.oldestHours !== undefined" class="todo-age">
          最久 {{ formatHours(todo.oldestHours) }}
        </span>
        <span class="todo-target">{{ targetLabel(todo) }} →</span>
      </button>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AgentEvalTodo } from '@/types/agentEval'
import { formatHours } from './format'

const props = defineProps<{ todos: AgentEvalTodo[] }>()
const emit = defineEmits<{ (e: 'select', todo: AgentEvalTodo): void }>()

/** 待办总项数（按数量求和）。 */
const totalCount = computed(() => props.todos.reduce((sum, item) => sum + (item.count || 0), 0))

/** 待办色调：超预算/评估失败/事故用警示色，复核用主色。 */
function todoTone(todo: AgentEvalTodo): string {
  if (todo.type === 'BUDGET_EXCEEDED' || todo.type === 'EVAL_FAILED') return 'danger'
  if (todo.type === 'INCIDENT_OPEN') return 'warn'
  return 'primary'
}

/** 跳转目标的展示名。 */
function targetLabel(todo: AgentEvalTodo): string {
  if (todo.type === 'EVAL_FAILED' || todo.target === 'reviews') return '复核队列'
  if (todo.target === 'incidents') return '事故台账'
  if (todo.target === 'cost') return '成本卡'
  return todo.target || '查看'
}

/** 悬浮提示。 */
function todoTip(todo: AgentEvalTodo): string {
  return `${todo.label}：${todo.count} 项${todo.oldestHours !== null && todo.oldestHours !== undefined ? `，最久等待 ${formatHours(todo.oldestHours)}` : ''}，点击前往${targetLabel(todo)}`
}
</script>

<style scoped lang="less">
.todo-panel {
  background: #fff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;
  margin-bottom: 10px;
}
.todo-panel > header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  border-bottom: 1px solid #f1f5f9;
}
.todo-head { display: flex; align-items: center; gap: 7px; min-width: 0; }
.todo-head h3 { margin: 0; font-size: 13px; color: #0f172a; }
.todo-hint { color: #94a3b8; font-size: 10px; }
.todo-list { display: flex; flex-wrap: wrap; gap: 8px; padding: 9px 12px 11px; }
.todo-item {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  border: 1px solid #e2e8f0;
  border-left: 3px solid #94a3b8;
  background: #f8fafc;
  border-radius: 7px;
  padding: 6px 9px;
  font: 11px inherit;
  color: #334155;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease;
  text-align: left;
}
.todo-item:hover { background: #f1f5f9; border-color: #93c5fd; }
.todo-item.primary { border-left-color: #2563eb; }
.todo-item.warn { border-left-color: #f59e0b; }
.todo-item.danger { border-left-color: #ef4444; }
.todo-label { font-weight: 600; color: #1e293b; }
.todo-count {
  min-width: 20px;
  text-align: center;
  background: #e0e7ff;
  color: #1d4ed8;
  border-radius: 9px;
  padding: 0 6px;
  font-size: 11px;
  font-weight: 700;
  line-height: 17px;
}
.todo-item.danger .todo-count { background: #fee2e2; color: #b91c1c; }
.todo-item.warn .todo-count { background: #fef3c7; color: #b45309; }
.todo-age { color: #64748b; font-size: 10px; }
.todo-target { color: #2563eb; font-size: 10px; white-space: nowrap; }
.empty { padding: 12px; color: #94a3b8; font-size: 11px; }
</style>
