<script setup lang="ts">
defineProps<{
  dissolved: boolean
  authenticated: boolean
}>()

const emit = defineEmits<{
  leave: []
  login: []
}>()
</script>

<template>
  <div v-if="dissolved" class="tbl-overlay">
    <div class="tbl-modal">
      <p class="eyebrow">ROOM CLOSED</p>
      <h2>牌桌已解散</h2>
      <p class="tbl-modal-sub">管理员已关闭这张牌桌。</p>
      <button class="tbl-btn primary wide" type="button" @click="emit('leave')">返回大厅</button>
    </div>
  </div>

  <div v-if="!authenticated" class="tbl-overlay">
    <div class="tbl-modal">
      <p class="eyebrow">SIGN IN</p>
      <h2>请先登录</h2>
      <p class="tbl-modal-sub">登录后会自动回到这张牌桌。</p>
      <button class="tbl-btn primary wide" type="button" @click="emit('login')">前往登录</button>
    </div>
  </div>
</template>
