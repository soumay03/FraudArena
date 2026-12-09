import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const apiProxy = { '/api': { target: process.env.FRAUD_ARENA_API_PROXY ?? 'http://127.0.0.1:8080', changeOrigin: false } }

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: { proxy: apiProxy },
  preview: { proxy: apiProxy },
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (/\/node_modules\/(?:react|react-dom|scheduler)\//.test(id)) return 'react'
          if (/\/node_modules\/(?:recharts|victory-vendor|d3-[^/]+)\//.test(id)) return 'charts'
        },
      },
    },
  },
})
