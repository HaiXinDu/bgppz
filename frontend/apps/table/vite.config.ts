import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  base: '/table/',
  build: {
    rollupOptions: {
      output: {
        manualChunks: {
          'vendor-vue': ['vue'],
          'vendor-ws': ['@stomp/stompjs']
        }
      }
    }
  },
  resolve: {
    alias: {
      '@wz/ui': fileURLToPath(new URL('../../packages/ui/src', import.meta.url))
    }
  },
  define: {
    global: 'globalThis'
  },
  server: {
    host: '127.0.0.1',
    port: 5174,
    strictPort: true,
    allowedHosts: true,
    proxy: {
      '/api': { target: 'http://127.0.0.1:8081', changeOrigin: true },
      '/ws': { target: 'ws://127.0.0.1:8081', ws: true }
    }
  }
})
