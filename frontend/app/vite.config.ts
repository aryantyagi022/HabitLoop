import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vitest/config';

const API_TARGET = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env.API_TARGET ?? 'http://localhost:8088';

export default defineConfig({
  plugins: [sveltekit()],
  server: { port: 5173, proxy: { '/api': { target: API_TARGET, changeOrigin: true } } },
  preview: { port: 4173, proxy: { '/api': { target: API_TARGET, changeOrigin: true } } },
  test: { include: ['src/**/*.test.ts'] }
});
