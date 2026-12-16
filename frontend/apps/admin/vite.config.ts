import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  base: '/admin/',
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          'vendor-vue': ['vue', 'pinia']
        }
      }
    }
  },
  resolve: {
    alias: {
      '@wz/ui': fileURLToPath(new URL('../../packages/ui/src', import.meta.url))
    }
  },
  server: {
    host: '127.0.0.1',
    port: 5175,
    strictPort: true,
    allowedHosts: true,
    proxy: {
      '/api': { target: 'http://127.0.0.1:8081', changeOrigin: true }
    }
  }
})
