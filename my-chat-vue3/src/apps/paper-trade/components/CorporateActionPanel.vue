<template>
  <div class="corp">
    <div class="corp-form">
      <el-input v-model="form.symbol" size="small" placeholder="代码，如 600519" style="width: 130px" />
      <el-date-picker
        v-model="form.exDate"
        size="small"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="除权日"
        style="width: 140px"
      />
      <el-select v-model="form.type" size="small" style="width: 140px" @change="onTypeChange">
        <el-option label="现金分红" value="CASH_DIVIDEND" />
        <el-option label="送转股" value="STOCK_DIVIDEND" />
        <el-option label="拆股" value="SPLIT" />
        <el-option label="配股" value="RIGHTS" />
      </el-select>
      <template v-if="form.type === 'CASH_DIVIDEND'">
        <el-input-number v-model="form.cashPerShare" size="small" :min="0" :step="0.01" :precision="4" placeholder="每股现金" controls-position="right" style="width: 130px" />
        <el-input-number v-model="form.taxRate" size="small" :min="0" :max="1" :step="0.05" :precision="2" placeholder="税率" controls-position="right" style="width: 110px" />
      </template>
      <el-input-number v-else-if="form.type === 'STOCK_DIVIDEND'" v-model="form.sharesPerShare" size="small" :min="0" :step="0.1" :precision="4" placeholder="每股送转" controls-position="right" style="width: 130px" />
      <el-input-number v-else-if="form.type === 'SPLIT'" v-model="form.splitRatio" size="small" :min="0" :step="0.1" :precision="4" placeholder="拆股比例" controls-position="right" style="width: 130px" />
      <template v-else>
        <el-input-number v-model="form.rightsRatio" size="small" :min="0" :step="0.05" :precision="4" placeholder="配股比例" controls-position="right" style="width: 130px" />
        <el-input-number v-model="form.subscriptionPrice" size="small" :min="0" :step="0.1" :precision="4" placeholder="配股价" controls-position="right" style="width: 120px" />
      </template>
      <el-input v-model="form.note" size="small" placeholder="备注（可选）" style="width: 160px" />
      <el-button size="small" type="primary" :loading="saving" @click="onAdd">新增事件</el-button>
    </div>
    <el-table :data="rows" size="small" stripe max-height="240" empty-text="暂无公司行为事件">
      <el-table-column prop="exDate" label="除权日" width="100" />
      <el-table-column prop="symbol" label="代码" width="90" />
      <el-table-column label="类型" width="90">
        <template #default="{ row }">{{ typeLabel(row.type) }}</template>
      </el-table-column>
      <el-table-column label="参数" min-width="220">
        <template #default="{ row }">{{ paramText(row) }}</template>
      </el-table-column>
      <el-table-column label="已应用" width="76">
        <template #default="{ row }">
          <el-tag size="small" :type="row.applied ? 'success' : 'info'" effect="plain">
            {{ row.applied ? '是' : '否' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="note" label="备注" min-width="120" show-overflow-tooltip />
      <el-table-column label="操作" width="76">
        <template #default="{ row }">
          <el-button link type="danger" size="small" :disabled="row.applied" @click="onDelete(row)">
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { paperTradeApi } from '@/apps/paper-trade/api'
import type { PaperCorporateAction, PaperCorporateActionRequest } from '@/apps/paper-trade/types'

const rows = ref<PaperCorporateAction[]>([])
const saving = ref(false)
const form = reactive<PaperCorporateActionRequest>({
  symbol: '',
  exDate: '',
  type: 'CASH_DIVIDEND',
  cashPerShare: 0,
  taxRate: 0,
  sharesPerShare: 0,
  splitRatio: 0,
  rightsRatio: 0,
  subscriptionPrice: 0,
  note: '',
})

/** 加载事件列表。 */
async function load() {
  try {
    rows.value = await paperTradeApi.corporateActions()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '加载公司行为失败')
  }
}

/** 切换类型时清空不适用的参数。 */
function onTypeChange() {
  form.cashPerShare = 0
  form.taxRate = 0
  form.sharesPerShare = 0
  form.splitRatio = 0
  form.rightsRatio = 0
  form.subscriptionPrice = 0
}

/** 新增公司行为事件。 */
async function onAdd() {
  if (!form.symbol.trim() || !form.exDate) {
    ElMessage.warning('请输入代码和除权日')
    return
  }
  saving.value = true
  try {
    await paperTradeApi.addCorporateAction({ ...form, symbol: form.symbol.trim() })
    ElMessage.success('公司行为已新增，将在除权日开盘前应用')
    form.symbol = ''
    form.note = ''
    await load()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '新增失败')
  } finally {
    saving.value = false
  }
}

/** 删除未应用事件。 */
async function onDelete(row: PaperCorporateAction) {
  try {
    await ElMessageBox.confirm(`确认删除 ${row.symbol} ${row.exDate} 的公司行为？`, '删除事件', { type: 'warning' })
  } catch {
    return
  }
  try {
    await paperTradeApi.deleteCorporateAction(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error(e instanceof Error ? e.message : '删除失败')
  }
}

function typeLabel(type: string) {
  return ({
    CASH_DIVIDEND: '现金分红',
    STOCK_DIVIDEND: '送转股',
    SPLIT: '拆股',
    RIGHTS: '配股',
  } as Record<string, string>)[type] || type
}

function paramText(row: PaperCorporateAction) {
  if (row.type === 'CASH_DIVIDEND') {
    return `每股 ${row.cashPerShare ?? 0}，税率 ${row.taxRate ?? 0}`
  }
  if (row.type === 'STOCK_DIVIDEND') return `每股送转 ${row.sharesPerShare ?? 0}`
  if (row.type === 'SPLIT') return `比例 ${row.splitRatio ?? 0}`
  return `配股比例 ${row.rightsRatio ?? 0}，配股价 ${row.subscriptionPrice ?? 0}`
}

onMounted(load)
</script>

<style scoped lang="less">
.corp {
  .corp-form {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    margin-bottom: 10px;
  }
}
</style>
