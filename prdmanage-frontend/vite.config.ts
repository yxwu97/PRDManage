import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { version, releaseInfo } from './package.json'

export default defineConfig(({ mode }) => {
  const environment = loadEnv(mode, process.cwd(), 'PRD_')
  const apiUrl = environment.PRD_API_URL || 'http://127.0.0.1:18027'
  const apiProxy = { target: apiUrl, changeOrigin: false }
  const proxy = { '/api': apiProxy, '/actuator/health': apiProxy }

  return {
    plugins: [vue(), {
      name: 'prdmanage-release',
      generateBundle() {
        this.emitFile({ type: 'asset', fileName: 'version.json', source: JSON.stringify({ version, ...releaseInfo }) })
      },
    }],
    server: {
      host: '127.0.0.1',
      port: 15127,
      strictPort: true,
      proxy,
    },
    preview: {
      host: '127.0.0.1',
      port: 15127,
      strictPort: true,
      proxy,
    },
  }
})
