import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vitest/config';

// The app always calls same-origin `/api/*`. Locally Vite proxies that to the nginx
// gateway (ALB stand-in); on AWS CloudFront routes `/api/*` to the ALB. Same origin
// everywhere => no CORS configuration needed on any microservice.
const API_TARGET = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env.API_TARGET ?? 'http://localhost:8088';

export default defineConfig({
  plugins: [sveltekit()],
  server: { port: 5173, proxy: { '/api': { target: API_TARGET, changeOrigin: true } } },
  preview: { port: 4173, proxy: { '/api': { target: API_TARGET, changeOrigin: true } } },
  test: { include: ['src/**/*.test.ts'] }
});
