<template>
  <div class="page agent-page">
    <div class="page-header">
      <div>
        <div class="page-title">AI 智能助手</div>
        <div class="page-desc">自然语言操控仓储业务，自动调用库存/订单等工具完成查询与操作</div>
      </div>
      <el-button plain :icon="Refresh" :loading="clearing" @click="newSession">新会话</el-button>
    </div>

    <div class="chat-card">
      <!-- 消息区 -->
      <div class="chat-body" ref="bodyRef">
        <div v-if="!messages.length" class="empty">
          <div class="empty-icon">🤖</div>
          <div class="empty-title">你好，我是智仓云 AI 助手</div>
          <div class="empty-desc">你可以这样问我：</div>
          <div class="quick-list">
            <div v-for="q in quickQuestions" :key="q" class="quick-item" @click="send(q)">{{ q }}</div>
          </div>
        </div>

        <template v-for="(m, i) in messages" :key="i">
          <div class="msg" :class="m.role === 'user' ? 'msg--user' : 'msg--assistant'">
            <div class="msg-avatar" :class="m.role === 'user' ? 'avatar--user' : 'avatar--ai'">
              {{ m.role === 'user' ? '我' : 'AI' }}
            </div>
            <div class="msg-bubble">
              <div class="msg-text">{{ m.content }}</div>
              <div v-if="m.role === 'assistant' && m.tools" class="tool-trace">
                <el-tag v-for="t in m.tools" :key="t" size="small" effect="plain" type="info" style="margin-right: 6px">
                  ⚙ {{ t }}
                </el-tag>
              </div>
            </div>
          </div>
          <div v-if="i === messages.length - 1 && thinking" class="msg msg--assistant">
            <div class="msg-avatar avatar--ai">AI</div>
            <div class="msg-bubble typing">
              <span></span><span></span><span></span>
            </div>
          </div>
        </template>
      </div>

      <!-- 输入区 -->
      <div class="chat-input">
        <el-input
          v-model="input"
          type="textarea"
          :rows="2"
          resize="none"
          placeholder="输入你的仓储问题，Enter 发送"
          @keydown.enter.exact.prevent="send()"
        />
        <div class="chat-input-bar">
          <span class="hint">AI 结果仅供参考，关键操作请人工确认</span>
          <el-button type="primary" :icon="Promotion" :loading="thinking" @click="send()">发送</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, nextTick, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Promotion } from '@element-plus/icons-vue'
import { agentApi } from '@/api/agent'
import { useUserStore } from '@/stores/user'

interface Msg {
  role: 'user' | 'assistant'
  content: string
  tools?: string[]
}

const user = useUserStore()
const messages = ref<Msg[]>([])
const input = ref('')
const thinking = ref(false)
const clearing = ref(false)
const bodyRef = ref<HTMLElement>()

const quickQuestions = [
  '查询当前库存',
  '有哪些商品',
  '帮我看看低库存预警',
  '最近的入库单有哪些'
]

function scrollToBottom() {
  nextTick(() => {
    bodyRef.value?.scrollTo({ top: bodyRef.value.scrollHeight, behavior: 'smooth' })
  })
}

async function send(text?: string) {
  const content = (text ?? input.value).trim()
  if (!content || thinking.value) return
  input.value = ''
  messages.value.push({ role: 'user', content })
  thinking.value = true
  scrollToBottom()
  try {
    const res = await agentApi.chat({ sessionId: user.user?.userId?.toString() || 'default', message: content })
    const tools = res.toolTrace ? res.toolTrace.split(',').filter(Boolean).map((t) => t.trim()) : []
    messages.value.push({ role: 'assistant', content: res.reply || '(无回复)', tools })
  } catch {
    messages.value.push({ role: 'assistant', content: '抱歉，AI 服务暂时不可用，请稍后再试。' })
  } finally {
    thinking.value = false
    scrollToBottom()
  }
}

function newSession() {
  messages.value = []
  ElMessage.success('已开启新会话')
}

onMounted(scrollToBottom)
</script>

<style scoped lang="scss">
.agent-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 56px - 32px);
}
.chat-card {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 14px;
  overflow: hidden;
}
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 24px;
  background: linear-gradient(180deg, var(--bg) 0%, var(--surface) 100%);
}
.empty {
  text-align: center;
  padding: 60px 0;
  color: var(--ink-400);
  .empty-icon { font-size: 52px; }
  .empty-title { font-size: 18px; font-weight: 600; color: var(--ink-800); margin: 16px 0 8px; }
  .empty-desc { font-size: 13px; margin-bottom: 20px; }
}
.quick-list {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
  max-width: 560px;
  margin: 0 auto;
}
.quick-item {
  padding: 8px 16px;
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 999px;
  font-size: 13px;
  color: var(--brand-600);
  cursor: pointer;
  transition: all 0.2s;
  &:hover {
    border-color: var(--brand-500);
    background: var(--brand-50);
    transform: translateY(-1px);
  }
}
.msg {
  display: flex;
  margin-bottom: 20px;
  gap: 12px;
  &--user { justify-content: flex-end; }
  &--assistant { justify-content: flex-start; }
}
.msg-avatar {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 600;
  flex-shrink: 0;
}
.avatar--ai {
  background: linear-gradient(135deg, var(--brand-600), var(--brand-800));
  color: #fff;
}
.avatar--user {
  background: var(--ink-100);
  color: var(--ink-700);
}
.msg-bubble {
  max-width: 72%;
  padding: 12px 16px;
  border-radius: 12px;
  font-size: 14px;
  line-height: 1.7;
  word-break: break-word;
}
.msg--user .msg-bubble {
  background: linear-gradient(135deg, var(--brand-600), var(--brand-700));
  color: #fff;
  border-bottom-right-radius: 4px;
}
.msg--assistant .msg-bubble {
  background: var(--surface);
  border: 1px solid var(--border);
  color: var(--ink-800);
  border-bottom-left-radius: 4px;
}
.tool-trace {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed var(--border);
  display: flex;
  flex-wrap: wrap;
}
.typing {
  display: flex;
  gap: 4px;
  align-items: center;
  span {
    width: 8px; height: 8px;
    border-radius: 50%;
    background: var(--brand-400);
    animation: bounce 1.2s infinite;
    &:nth-child(2) { animation-delay: 0.2s; }
    &:nth-child(3) { animation-delay: 0.4s; }
  }
}
@keyframes bounce {
  0%, 80%, 100% { transform: translateY(0); opacity: 0.5; }
  40% { transform: translateY(-6px); opacity: 1; }
}
.chat-input {
  border-top: 1px solid var(--border);
  padding: 14px;
  background: var(--surface);
}
.chat-input-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 10px;
  .hint { font-size: 12px; color: var(--ink-400); }
}
</style>
