import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';

/**
 * Electron ładuje dist/index.html przez file://. Moduły ES z atrybutem
 * crossorigin nie działają z file://, więc budujemy jeden bundle IIFE
 * i wstrzykujemy go jako zwykły <script defer>.
 */
const electronHtml = (): Plugin => ({
  name: 'electron-html',
  enforce: 'post',
  transformIndexHtml: {
    order: 'post',
    handler(html) {
      return html
        .replace(/<script type="module"( crossorigin)? src=/g, '<script defer src=')
        .replace(/ crossorigin/g, '');
    },
  },
});

export default defineConfig({
  root: '.',
  base: './',
  plugins: [react(), electronHtml()],
  build: {
    outDir: 'dist',
    emptyOutDir: true,
    modulePreload: false,
    rollupOptions: {
      output: { format: 'iife', inlineDynamicImports: true },
    },
  },
});
