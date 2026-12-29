import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  base: './',
  plugins: [react()],
  build: { outDir: 'dist', target: 'es2022', chunkSizeWarningLimit: 2000 },
  // Sólo esta compu.
  server: { port: 3000, host: '127.0.0.1', fs: { deny: ['.env', '.env.*', '*.{crt,pem}', '**/.git/**', '**/*.{keystore,jks}', '**/keystore.properties', '**/CLAUDE.local.md'] } },
});
