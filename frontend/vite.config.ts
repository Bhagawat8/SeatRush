import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const proxy = Object.fromEntries(['/api','/images/cover-','/oauth2/','/login/oauth2/'].map(path=>[path,'http://127.0.0.1:8080']))
export default defineConfig({
  plugins: [react()],
  server: { host: '127.0.0.1', strictPort: true, proxy },
  preview: { host: '127.0.0.1', proxy },
})
