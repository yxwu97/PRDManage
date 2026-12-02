<script setup lang="ts">
import type { Role } from '../../../api/role'
import StatusLabel from '../../../components/common/StatusLabel.vue'
import { formatTime } from '../../../utils/format'

defineProps<{ role: Role }>()
</script>
<template>
  <dl class="record-details">
    <dt>角色名称</dt><dd>{{ role.name }}</dd>
    <dt>角色编号</dt><dd class="mono">{{ role.roleCode }}</dd>
    <dt>来源</dt><dd>{{ role.roleSource === 'BUILTIN' ? '系统预置' : '自定义' }}</dd>
    <dt>状态</dt><dd><StatusLabel :status="role.status" /></dd>
    <dt>直接用户</dt><dd>{{ role.directUserCount }}</dd>
    <dt>分配部门</dt><dd>{{ role.departmentCount }}</dd>
    <dt>显示序号</dt><dd>{{ role.sortOrder }}</dd>
    <dt>更新时间</dt><dd>{{ formatTime(role.updateTime) }}</dd>
    <dt>角色描述</dt><dd class="role-description">{{ role.description || '—' }}</dd>
  </dl>
</template>
<style scoped>
.role-description { white-space: pre-wrap; }
</style>
