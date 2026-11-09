/**
 * WMS 开发用反向代理（临时方案，基于 fetch/undici）
 *
 * 背景：Vite 内置代理（http-proxy，基于 node:http 客户端）与 Spring Cloud Gateway 不兼容 ——
 * 网关响应为 `transfer-encoding: chunked` + `connection: close` 且含重复 Vary 头，
 * node:http 的解析器会报 "Parse Error: Data after `Connection: close`"，导致该请求 500。
 * 实测网关响应本身是合法的（原始 socket 抓包确认 chunked 编码正确、HTTP 状态 200），
 * 属于客户端解析器过于严格。
 *
 * 这里改用 Node 内置的 fetch（undici）：其响应解析更宽容，可正常处理上述响应。
 *
 * 用法：node dev-proxy.cjs [监听端口] [网关地址]
 *   node dev-proxy.cjs 8099 http://localhost:8090
 */
const http = require('node:http')

const LISTEN_PORT = Number(process.argv[2]) || 8099
const UPSTREAM = process.argv[3] || 'http://localhost:8090'

const server = http.createServer(async (req, res) => {
  try {
    // 收集请求体（登录/提交类请求需要）
    const chunks = []
    for await (const chunk of req) {
      chunks.push(chunk)
    }
    const body = chunks.length ? Buffer.concat(chunks) : undefined

    const upstreamResp = await fetch(UPSTREAM + req.url, {
      method: req.method,
      headers: {
        'content-type': req.headers['content-type'] || 'application/json',
        ...(req.headers.authorization ? { authorization: req.headers.authorization } : {})
      },
      body,
      redirect: 'manual'
    })

    // 只回传必要响应头，避免把上游 hop-by-hop 头（connection / transfer-encoding）带出去
    const outHeaders = { 'content-type': upstreamResp.headers.get('content-type') || 'application/json' }
    for (const h of ['x-sql-count', 'x-sql-slowest-ms', 'x-ratelimit-remaining']) {
      const v = upstreamResp.headers.get(h)
      if (v) outHeaders[h] = v
    }

    const buf = Buffer.from(await upstreamResp.arrayBuffer())
    res.writeHead(upstreamResp.status, { ...outHeaders, 'content-length': buf.length })
    res.end(buf)
  } catch (err) {
    console.error('[dev-proxy] 转发失败:', err.message)
    if (!res.headersSent) {
      res.writeHead(502, { 'content-type': 'application/json; charset=utf-8' })
    }
    res.end(JSON.stringify({ code: 502, message: '网关不可达：' + err.message }))
  }
})

server.listen(LISTEN_PORT, () => {
  console.log(`[dev-proxy] 已启动: http://localhost:${LISTEN_PORT}  →  ${UPSTREAM}`)
  console.log('[dev-proxy] 基于 fetch 转发，规避 node:http 对网关 chunked 响应的解析问题')
})
