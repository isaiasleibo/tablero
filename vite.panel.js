// El panel de administración: las pantallas de la app, con los datos del servidor. `npm run panel` lo deja en servidor/panel.
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({ base: '/admin/', mode: 'panel', plugins: [react()], publicDir: false, build: { outDir: 'servidor/panel', emptyOutDir: true, target: 'es2022', chunkSizeWarningLimit: 2000, assetsInlineLimit: 0, rollupOptions: { input: 'panel.html' } } });
