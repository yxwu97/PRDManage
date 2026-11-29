import { defineStore } from 'pinia'
import { ref, watch } from 'vue'

export const themes = {
  'glacier-blue': '冰川蓝',
  'deep-space-teal': '深空青',
  'silver-purple': '银灰紫',
} as const
export type Theme = keyof typeof themes
const themeKey = 'prdmanage.theme'

export const useThemeStore = defineStore('theme', () => {
  const stored = localStorage.getItem(themeKey)
  const theme = ref<Theme>(stored && Object.hasOwn(themes, stored) ? stored as Theme : 'glacier-blue')

  watch(theme, value => {
    document.documentElement.dataset.theme = value
    localStorage.setItem(themeKey, value)
  }, { immediate: true, flush: 'sync' })

  return { theme }
})
