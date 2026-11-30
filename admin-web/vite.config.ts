import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src')
    }
  },
  server: {
    port: 5173,
    fs: {
      strict: false
    },
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: {
    rollupOptions: {
      output: {
        // 第三方依赖按库拆分，避免单文件 1MB+ 的入口 chunk，并让大库各自独立长缓存。
        // element-plus 在 main.ts 里仍是全量注册（app.use(ElementPlus)），单个 chunk 达 900kB+，
        // 因此再按其内部结构拆成：聚合入口 / 共享 hooks+utils / 3 个组件桶。
        // 拆分前提已核实：components 不反向 import 聚合入口，shared 也不 import components，故无循环 chunk。
        manualChunks(id: string) {
          const path = id.replace(/\\/g, '/')
          if (!path.includes('/node_modules/')) return
          if (path.includes('/echarts/') || path.includes('/zrender/')) return 'echarts-vendor'
          if (path.includes('/axios/')) return 'axios'
          if (path.includes('/@element-plus/icons-vue/')) return 'element-plus-icons'
          if (path.includes('/element-plus/')) {
            const component = path.match(/\/element-plus\/es\/components\/([^/]+)\//)
            if (component) return `element-plus-ui-${component[1].charCodeAt(0) % 3}`
            if (/\/element-plus\/es\/(index|defaults|component|make-installer)\.mjs$/.test(path)) {
              return 'element-plus-entry'
            }
            return 'element-plus-shared'
          }
          if (path.includes('/vue/') || path.includes('/vue-router/') || path.includes('/pinia/') || path.includes('/@vue/')) {
            return 'vue-vendor'
          }
          return 'vendor'
        }
      }
    }
  }
})
