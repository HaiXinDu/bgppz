<script setup lang="ts">
import type { AuditRecord } from '../api'
import { auditActionLabel, formatTime } from '../utils/format'

defineProps<{
  items: AuditRecord[]
  total: number
  actions: string[]
  action: string
  offset: number
  limit: number
}>()

const emit = defineEmits<{
  changeAction: [action: string]
  loadPage: [offset: number]
}>()

function onSelect(event: Event) {
  emit('changeAction', (event.target as HTMLSelectElement).value)
}
</script>

<template>
  <section class="card">
    <header class="card-head">
      <h3>操作审计流水</h3>
      <div class="filters">
        <select :value="action" @change="onSelect">
          <option value="">全部动作</option>
          <option v-for="act in actions" :key="act" :value="act">{{ auditActionLabel(act) }}</option>
        </select>
      </div>
    </header>

    <div v-if="items.length" class="table-wrap">
      <table class="tabular">
        <thead>
          <tr><th>动作</th><th>操作人</th><th>关联对象</th><th>明细</th><th>时间</th></tr>
        </thead>
        <tbody>
          <tr v-for="item in items" :key="item.id">
            <td><span class="tag muted" :title="item.action">{{ auditActionLabel(item.action) }}</span></td>
            <td>{{ item.actor }}</td>
            <td class="mono">
              <span v-if="item.policy_id">策略 #{{ item.policy_id }}</span>
              <span v-else-if="item.hand_id">局 #{{ item.hand_id }}</span>
              <span v-else-if="item.user_id">用户 #{{ item.user_id }}</span>
              <span v-else>—</span>
            </td>
            <td>{{ item.detail || '—' }}</td>
            <td>{{ formatTime(item.created_at) }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="empty">暂无审计流水</p>

    <div v-if="total > 0" class="pager tabular">
      <button type="button" class="btn mini" :disabled="offset <= 0" @click="emit('loadPage', Math.max(0, offset - limit))">
        上一页
      </button>
      <span>{{ offset + 1 }}–{{ Math.min(total, offset + limit) }} / {{ total }}</span>
      <button type="button" class="btn mini" :disabled="offset + limit >= total" @click="emit('loadPage', offset + limit)">
        下一页
      </button>
    </div>
  </section>
</template>
