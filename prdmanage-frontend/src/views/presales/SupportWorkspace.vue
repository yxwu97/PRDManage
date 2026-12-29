<script setup lang="ts">
import { useRoute } from 'vue-router'
import { supportTab } from '../../api/supportTypes'
import { useSessionStore } from '../../stores/session'
import PresalesList from './PresalesList.vue'
import SupportTabs from './SupportTabs.vue'
import IssueList from '../issue/IssueList.vue'

const route = useRoute()
const tab = supportTab(route.query.tab)
const session = useSessionStore()
</script>

<template>
  <template v-if="!tab">
    <SupportTabs />
    <p class="inline-error" role="alert">未知技术支持类型，请重新选择。</p>
  </template>
  <template v-else-if="tab === 'BSCM04'">
    <IssueList v-if="session.can('ISSUE', 'VIEW')" operations />
    <template v-else>
      <SupportTabs />
      <p role="alert" class="inline-error">没有工单查看权限，无法查看运维支持。</p>
    </template>
  </template>
  <PresalesList v-else :key="tab" :workflow-type="tab" />
</template>
