<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { WzIcon } from '@wz/ui'
import { api, type RbacPermission, type RbacRole } from '../api'
import StatusBadge from './ui/StatusBadge.vue'
import { useAuthStore } from '../stores/auth'
import { useUiStore } from '../stores/ui'

const auth = useAuthStore()
const ui = useUiStore()

const roles = ref<RbacRole[]>([])
const permissions = ref<RbacPermission[]>([])
const selectedCode = ref('')
const permKeyword = ref('')
const busy = ref(false)
const error = ref('')
const message = ref('')

const form = reactive({
  code: '',
  name: '',
  description: '',
  permissions: [] as string[]
})

const groupLabels: Record<string, string> = {
  policy: '发牌策略',
  hand: '对局与复盘',
  alert: '分布告警',
  audit: '审计流水',
  stats: '统计与游戏',
  user: '用户管理',
  recharge: '充值审核',
  table: '在线牌桌',
  system: '系统配置',
  rbac: '角色权限'
}

const groups = computed(() => {
  const kw = permKeyword.value.trim().toLowerCase()
  const map = new Map<string, RbacPermission[]>()
  for (const permission of permissions.value) {
    if (
      kw &&
      !permission.name.toLowerCase().includes(kw) &&
      !permission.code.toLowerCase().includes(kw) &&
      !(groupLabels[permission.groupCode] ?? permission.groupCode).toLowerCase().includes(kw)
    ) {
      continue
    }
    const list = map.get(permission.groupCode) ?? []
    list.push(permission)
    map.set(permission.groupCode, list)
  }
  return [...map.entries()]
})

const isNew = computed(() => !selectedCode.value)
const selected = computed(() => roles.value.find((role) => role.code === selectedCode.value) ?? null)
const isSuper = computed(() => selectedCode.value === 'SUPER_ADMIN')
const readOnly = computed(() => isSuper.value || selectedCode.value === 'PLAYER')

async function load() {
  error.value = ''
  try {
    const [roleData, permissionData] = await Promise.all([
      api<RbacRole[]>('/api/sys/rbac/roles'),
      api<RbacPermission[]>('/api/sys/rbac/permissions')
    ])
    roles.value = roleData
    permissions.value = permissionData
    if (!selectedCode.value && roleData.length) {
      selectRole(roleData[0])
    } else if (selectedCode.value) {
      const current = roleData.find((role) => role.code === selectedCode.value)
      if (current) selectRole(current)
    }
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  }
}

function selectRole(role: RbacRole) {
  selectedCode.value = role.code
  form.code = role.code
  form.name = role.name
  form.description = role.description ?? ''
  form.permissions = [...role.permissions]
  error.value = ''
  message.value = ''
}

function newRole() {
  selectedCode.value = ''
  form.code = ''
  form.name = ''
  form.description = ''
  form.permissions = []
  error.value = ''
  message.value = ''
}

function hasPermission(code: string): boolean {
  return form.permissions.includes(code)
}

function permissionDisabled(permission: RbacPermission): boolean {
  if (readOnly.value) return true
  return permission.sensitive && !isSuper.value
}

function togglePermission(code: string, sensitive: boolean) {
  if (readOnly.value) return
  if (sensitive && !isSuper.value) return
  const index = form.permissions.indexOf(code)
  if (index >= 0) form.permissions.splice(index, 1)
  else form.permissions.push(code)
}

function toggleGroup(items: RbacPermission[], selectAll: boolean) {
  if (readOnly.value) return
  for (const perm of items) {
    if (permissionDisabled(perm)) continue
    const idx = form.permissions.indexOf(perm.code)
    if (selectAll && idx < 0) form.permissions.push(perm.code)
    if (!selectAll && idx >= 0) form.permissions.splice(idx, 1)
  }
}

async function save() {
  error.value = ''
  message.value = ''
  if (!form.code.trim() || !form.name.trim()) {
    error.value = '角色编码和名称不能为空'
    return
  }
  busy.value = true
  try {
    const body = {
      code: form.code.trim().toUpperCase(),
      name: form.name.trim(),
      description: form.description.trim(),
      permissions: form.permissions
    }
    const success = isNew.value ? '角色已创建' : '角色已保存'
    if (isNew.value) {
      await api('/api/sys/rbac/roles', { method: 'POST', body: JSON.stringify(body) })
    } else {
      await api(`/api/sys/rbac/roles/${encodeURIComponent(selectedCode.value)}`, {
        method: 'PUT',
        body: JSON.stringify(body)
      })
    }
    selectedCode.value = body.code
    await load()
    await auth.loadRoleOptions()
    message.value = success
    ui.notify(success)
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

async function remove() {
  if (!selected.value || selected.value.builtIn) return
  const ok = await ui.confirm({
    title: `删除角色「${selected.value.name}」？`,
    message: '删除后该角色编码将被移除，请确保不再依赖该自定义角色。',
    detail: `角色编码：${selected.value.code}`,
    confirmText: '确认删除',
    tone: 'danger'
  })
  if (!ok) return
  busy.value = true
  error.value = ''
  try {
    await api(`/api/sys/rbac/roles/${encodeURIComponent(selected.value.code)}`, { method: 'DELETE' })
    selectedCode.value = ''
    await load()
    await auth.loadRoleOptions()
    message.value = '角色已删除'
    ui.notify('角色已删除')
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

onMounted(load)

defineExpose({ reload: load })
</script>

<template>
  <section class="rbac">
    <aside class="card role-panel">
      <header class="card-head">
        <div>
          <h2>角色列表</h2>
          <p class="card-sub">共 {{ roles.length }} 个角色</p>
        </div>
        <button class="btn mini primary" type="button" @click="newRole">
          <WzIcon name="plus" :size="13" />
          <span>新建角色</span>
        </button>
      </header>

      <div class="role-list">
        <button
          v-for="role in roles"
          :key="role.code"
          class="role-item"
          :class="{ on: role.code === selectedCode }"
          type="button"
          @click="selectRole(role)"
        >
          <span class="role-main">
            <b>{{ role.name }}</b>
            <em class="mono">{{ role.code }}</em>
          </span>
          <span class="role-meta tabular">
            <StatusBadge v-if="role.builtIn" tone="muted">内置</StatusBadge>
            <StatusBadge :tone="role.code === selectedCode ? 'gold' : 'muted'">
              {{ role.permissions.length }}
            </StatusBadge>
          </span>
        </button>
      </div>
    </aside>

    <section class="card editor">
      <header class="card-head">
        <div>
          <h2>{{ isNew ? '新建角色' : `编辑角色 · ${selected?.name ?? ''}` }}</h2>
          <p class="card-sub">已选 {{ form.permissions.length }} / {{ permissions.length }} 项权限</p>
        </div>
        <button
          v-if="selected && !selected.builtIn"
          class="btn mini danger"
          type="button"
          :disabled="busy"
          @click="remove"
        >
          删除角色
        </button>
      </header>

      <p v-if="error" class="alert" role="alert">{{ error }}</p>
      <p v-if="message" class="ok" role="status">{{ message }}</p>

      <div class="form-grid">
        <label>
          角色编码
          <input v-model="form.code" :disabled="!isNew" placeholder="例如 READONLY" />
        </label>
        <label>
          角色名称
          <input v-model="form.name" placeholder="例如 只读审计" />
        </label>
        <label class="wide">
          描述
          <input v-model="form.description" placeholder="说明该角色适用的运营岗位（可选）" />
        </label>
      </div>

      <p v-if="readOnly" class="notice-gold" style="margin-top: 12px">
        {{ isSuper ? '超级管理员默认拥有系统全部权限，不可裁剪。' : '普通玩家角色不可被授予后台管理权限。' }}
      </p>

      <div class="perm-toolbar">
        <h4>权限分配矩阵</h4>
        <input v-model="permKeyword" class="input" placeholder="筛选权限名称 / 编码" />
      </div>

      <div class="permission-groups">
        <div v-for="[group, items] in groups" :key="group" class="permission-group">
          <div class="pg-head">
            <h3>{{ groupLabels[group] ?? group }}</h3>
            <div v-if="!readOnly" class="pg-ops">
              <button type="button" class="pg-link" @click="toggleGroup(items, true)">全选</button>
              <button type="button" class="pg-link" @click="toggleGroup(items, false)">清空</button>
            </div>
          </div>

          <label
            v-for="permission in items"
            :key="permission.code"
            class="permission"
            :class="{ disabled: permissionDisabled(permission) }"
          >
            <input
              type="checkbox"
              :checked="hasPermission(permission.code)"
              :disabled="permissionDisabled(permission)"
              @change="togglePermission(permission.code, permission.sensitive)"
            />
            <span class="perm-name">{{ permission.name }}</span>
            <StatusBadge v-if="permission.sensitive" tone="warn">敏感</StatusBadge>
          </label>
        </div>
      </div>

      <div class="foot">
        <button class="btn primary" type="button" :disabled="busy || readOnly" @click="save">
          {{ isNew ? '创建角色' : '保存权限' }}
        </button>
        <span v-if="selected?.builtIn" class="tip">内置角色编码不可修改，删除会破坏默认分权机制。</span>
      </div>
    </section>
  </section>
</template>

<style scoped>
.rbac {
  display: grid;
  grid-template-columns: 290px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.role-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.role-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
  color: var(--text-primary);
  text-align: left;
  cursor: pointer;
  transition: border-color var(--dur-fast) ease, background var(--dur-fast) ease;
}

.role-item:hover {
  border-color: var(--border-default);
}

.role-item.on {
  border-color: var(--border-gold);
  background: var(--accent-gold-soft);
}

.role-main b {
  display: block;
  font-size: 13px;
}

.role-main em {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  font-style: normal;
  color: var(--text-muted);
}

.role-meta {
  display: inline-flex;
  gap: 5px;
  flex: none;
}

.perm-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 18px 0 12px;
  flex-wrap: wrap;
}

.perm-toolbar h4 {
  margin: 0;
  font-size: 13px;
  color: var(--text-primary);
}

.permission-groups {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.permission-group {
  padding: 12px 14px;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: var(--bg-inset);
}

.pg-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--border-subtle);
}

.pg-head h3 {
  margin: 0;
  font-size: 12px;
  font-weight: 700;
  color: var(--accent-gold-hi);
}

.pg-ops {
  display: inline-flex;
  gap: 8px;
}

.pg-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-muted);
  font-size: 11px;
  cursor: pointer;
}

.pg-link:hover {
  color: var(--accent-gold-hi);
}

.permission {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 0;
  font-size: 12.5px;
  color: var(--text-secondary);
  cursor: pointer;
}

.permission.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.permission input {
  accent-color: var(--accent-gold);
}

.perm-name {
  flex: 1;
}

.foot {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border-subtle);
}

@media (max-width: 960px) {
  .rbac,
  .permission-groups {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
