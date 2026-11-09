import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig({
  plugins: [
    vue(),
    AutoImport({
      resolvers: [ElementPlusResolver()],
      dts: 'src/auto-imports.d.ts'
    }),
    Components({
      resolvers: [ElementPlusResolver({ importStyle: 'sass' })],
      dts: 'src/components.d.ts'
    })
  ],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  css: {
    preprocessorOptions: {
      scss: {
        api: 'modern-compiler',
        additionalData: `@use "@/styles/element/index.scss" as *;`
      }
    }
  },
  server: {
    // 端口与网关地址都可用环境变量覆盖，默认值保持原样。
    // 这样「两个项目同时在本机跑」时不必手改配置文件：
    //   VITE_PORT=5174 npm run dev
    // 简历宝项目的前端也做了同样的处理（它默认代理到后端 8080）。
    port: Number(process.env.VITE_PORT) || 5173,
    proxy: {
      '/api': {
        // ⚠️ 开发环境指向 dev-proxy.cjs（fetch 版反向代理），而不是直连网关。
        //
        // 原因：Vite 内置代理基于 node:http 客户端，而 Spring Cloud Gateway 的响应是
        // transfer-encoding: chunked + connection: close（含重复 Vary 头）。
        // 网关响应本身合法（原始 socket 抓包确认 chunked 编码正确、状态 200），
        // 但 node:http 解析器会报 "Parse Error: Data after `Connection: close`"，导致请求 500。
        //
        // 启动方式（两个终端）：
        //   node dev-proxy.cjs 8099 http://localhost:8090   # 先起代理
        //   npm run dev                                      # 再起前端
        //
        // 若只想直连网关（不经过代理），设 VITE_GATEWAY_URL=http://localhost:8090 即可 ——
        // 此时浏览器对上述响应是宽容的，通常也能正常工作。
        target: process.env.VITE_GATEWAY_URL || 'http://localhost:8099',
        changeOrigin: true
      }
    }
  }
})
