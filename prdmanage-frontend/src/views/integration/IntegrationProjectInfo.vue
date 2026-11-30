<script setup lang="ts">
import type { IntegrationProject } from '../../api/integration'
import BusinessStatus from '../../components/common/BusinessStatus.vue'
import { projectStatuses, projectTypes } from './presentation'
defineProps<{ row: IntegrationProject }>()
</script>
<template>
  <dl class="record-details">
    <dt>项目编号</dt><dd>{{ row.projectNo }}</dd><dt>项目名称</dt><dd>{{ row.name }}</dd>
    <dt>OA关联客户名称</dt><dd class="full-span">{{ row.oaCustomerNames || '—' }}</dd>
    <dt>客户类型</dt><dd>{{ row.customerTypeLabel }}</dd><dt>项目类型</dt><dd>{{ projectTypes[row.projectType] }}</dd>
    <dt>负责人</dt><dd>{{ row.managerName ?? '—' }}</dd><dt>合作商</dt><dd>{{ row.partnerName ?? '—' }}</dd>
    <dt>省市</dt><dd>{{ [row.province, row.city].filter(Boolean).join(' · ') || '—' }}</dd><dt>详细地址</dt><dd>{{ row.address ?? '—' }}</dd>
    <dt>经度 / 纬度</dt><dd>{{ row.longitude ?? '—' }} / {{ row.latitude ?? '—' }}</dd>
    <dt>项目状态</dt><dd><BusinessStatus :status="row.status" :labels="projectStatuses" /><span v-if="row.archived"> · 已归档</span></dd>
    <dt>验收日期</dt><dd>{{ row.acceptedOn ?? '—' }}</dd><dt>说明</dt><dd>{{ row.description ?? '—' }}</dd>
  </dl>
</template>
