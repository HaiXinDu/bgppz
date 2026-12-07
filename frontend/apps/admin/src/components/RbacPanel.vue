<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { api, type RbacPermission, type RbacRole } from '../api'

const emit = defineEmits<{ changed: [] }>()

const roles = ref<RbacRole[]>([])
const permissions = ref<RbacPermission[]>([])
const selectedCode = ref('')
const busy = ref(false)
const error = ref('')
const message = ref('')

const form = reactive({
  code: '',
  name: '',
  description: '',
  permissions: [] as string[]
})

const groups = computed(() => {
  const map = new Map<string, RbacPermission[]>()
  for (const permission of permissions.value) {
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

const groupLabels: Record<string, string> = {
  policy: '策略',
  hand: '对局',
  alert: '告警',
  audit: '审计',
  stats: '统计',
  user: '用户',
  table: '牌桌',
  system: '系统',
  rbac: '权限管理'
}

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

function togglePermission(code: string, sensitive: boolean) {
  if (readOnly.value) return
  if (sensitive && !isSuper.value) return
  const index = form.permissions.indexOf(code)
  if (index >= 0) {
    form.permissions.splice(index, 1)
  } else {
    form.permissions.push(code)
  }
}

function permissionDisabled(permission: RbacPermission): boolean {
  if (readOnly.value) return true
  return permission.sensitive && !isSuper.value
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
      await api(`/api/sys/rbac/roles/${selectedCode.value}`, {
        method: 'PUT',
        body: JSON.stringify(body)
      })
    }
    selectedCode.value = body.code
    await load()
    message.value = success
    emit('changed')
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

async function remove() {
  if (!selected.value || selected.value.builtIn) {
    return
  }
  if (!window.confirm(`确认删除角色「${selected.value.name}」？`)) {
    return
  }
  busy.value = true
  error.value = ''
  try {
    await api(`/api/sys/rbac/roles/${selected.value.code}`, { method: 'DELETE' })
    selectedCode.value = ''
    await load()
    message.value = '角色已删除'
    emit('changed')
  } catch (e) {
    error.value = e instanceof Error ? e.message : String(e)
  } finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="rbac">
    <aside class="card role-panel">
      <header class="panel-head">
        <h2>角色</h2>
        <button class="btn mini primary" type="button" @click="newRole">新建角色</button>
      </header>
      <button
        v-for="role in roles"
        :key="role.code"
        class="role-item"
        :class="{ on: role.code === selectedCode }"
        type="button"
        @click="selectRole(role)"
      >
        <span>
          <b>{{ role.name }}</b>
          <em>{{ role.code }}</em>
        </span>
        <span class="role-meta">
          <i v-if="role.builtIn" class="tag muted">内置</i>
          <i class="tag off">{{ role.permissions.length }}</i>
        </span>
      </button>
    </aside>

    <section class="card editor">
      <header class="panel-head">
        <h2>{{ isNew ? '新建角色' : `编辑 ${selected?.name ?? ''}` }}</h2>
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

      <p v-if="error" class="alert">{{ error }}</p>
      <p v-if="message" class="ok">{{ message }}</p>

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
          <input v-model="form.description" placeholder="可选" />
        </label>
      </div>

      <p v-if="readOnly" class="tip">
        {{ isSuper ? '超级管理员始终拥有全部权限。' : '玩家角色不能拥有后台权限。' }}
      </p>

      <div class="permission-groups">
        <div v-for="[group, items] in groups" :key="group" class="permission-group">
          <h3>{{ groupLabels[group] ?? group }}</h3>
          <label v-for="permission in items" :key="permission.code" class="permission">
            <input
              type="checkbox"
              :checked="hasPermission(permission.code)"
              :disabled="permissionDisabled(permission)"
              @change="togglePermission(permission.code, permission.sensitive)"
            />
            <span>{{ permission.name }}</span>
            <i v-if="permission.sensitive" class="tag warn">敏感</i>
          </label>
        </div>
      </div>

      <div class="foot">
        <button class="btn primary" type="button" :disabled="busy || readOnly" @click="save">
          {{ isNew ? '创建角色' : '保存权限' }}
        </button>
        <span v-if="selected?.builtIn" class="tip">内置角色编码不可修改，删除会破坏默认分权。</span>
      </div>
    </section>
  </section>
</template>

<style scoped>
.rbac {
  display: grid;
  grid-template-columns: 280px minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.card {
  border-radius: 14px;
  background: rgba(18, 24, 32, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.07);
  padding: 18px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.panel-head h2 {
  margin: 0;
  font-size: 15px;
}

.role-panel {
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
  border-radius: 9px;
  border: 1px solid transparent;
  background: rgba(255, 255, 255, 0.03);
  color: #d6e0e8;
  text-align: left;
  cursor: pointer;
  font-family: inherit;
}

.role-item:hover {
  background: rgba(255, 255, 255, 0.06);
}

.role-item.on {
  border-color: rgba(230, 181, 102, 0.45);
  background: rgba(230, 181, 102, 0.08);
}

.role-item b {
  display: block;
  font-size: 13px;
}

.role-item em {
  display: block;
  margin-top: 3px;
  font-size: 11px;
  font-style: normal;
  color: #7d8b9a;
  letter-spacing: 0.04em;
}

.role-meta {
  display: inline-flex;
  gap: 4px;
  flex: none;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.form-grid label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: #8f9dad;
}

.form-grid label.wide {
  grid-column: 1 / -1;
}

.form-grid input {
  padding: 9px 11px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(8, 13, 18, 0.7);
  color: #e8eef4;
  font-family: inherit;
}

.permission-groups {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.permission-group h3 {
  margin: 0 0 8px;
  font-size: 12px;
  color: #e5c27b;
  letter-spacing: 0.06em;
}

.permission {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 0;
  font-size: 12px;
  color: #b9c6d2;
}

.permission input {
  accent-color: #e6b566;
}

.foot {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 18px;
}

.alert {
  margin: 0 0 12px;
  color: #f0857c;
  font-size: 12px;
}

.ok {
  margin: 0 0 12px;
  color: #6ee7a8;
  font-size: 12px;
}

.tip {
  margin: 0;
  font-size: 11.5px;
  color: #7d8b9a;
}

@media (max-width: 900px) {
  .rbac,
  .permission-groups {
    grid-template-columns: 1fr;
  }
}
</style>
