import { post } from '@/utils/request'

export interface ChatRequest {
  sessionId: string
  message: string
}

export interface ChatResponse {
  reply: string
  usedTools: boolean
  toolTrace: string
}

export const agentApi = {
  chat: (data: ChatRequest) => post<ChatResponse>('/agent/chat', data)
}
