import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '@/router'

/** 后端统一返回结构：{ code, message, data } */
export interface ApiResult<T = unknown> {
  code: number
  message: string
  data: T
}

const request = axios.create({
  baseURL: '/api',
  timeout: 15000
})

// 请求拦截：注入 token
request.interceptors.request.use((config) => {
  const token = localStorage.getItem('wms_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// 响应拦截：统一处理业务码
request.interceptors.response.use(
  (response): any => {
    const res = response.data as ApiResult
    // 下载类响应直接返回
    if (response.config.responseType === 'blob') return response
    // 业务码处理
    if (res.code === 200) {
      return res
    }
    // 403 套餐权限不足
    if (res.code === 403) {
      ElMessage.error(res.message || '当前套餐不支持此功能')
      return Promise.reject(res)
    }
    ElMessage.error(res.message || '请求失败')
    return Promise.reject(res)
  },
  (error) => {
    // HTTP 层错误
    if (error.response?.status === 401) {
      localStorage.removeItem('wms_token')
      ElMessage.error('登录已过期，请重新登录')
      router.push('/login')
    } else {
      ElMessage.error(error.response?.data?.message || error.message || '网络异常')
    }
    return Promise.reject(error)
  }
)

/** 泛型封装：直接返回 data */
export async function get<T = unknown>(url: string, params?: object): Promise<T> {
  const res = (await request.get(url, { params })) as unknown as ApiResult<T>
  return res.data
}

export async function getRaw<T = unknown>(url: string, params?: object): Promise<T> {
  const res = (await request.get(url, { params })) as unknown as ApiResult<T>
  return res.data
}

export async function post<T = unknown>(url: string, data?: object): Promise<T> {
  const res = (await request.post(url, data)) as unknown as ApiResult<T>
  return res.data
}

export async function put<T = unknown>(url: string, data?: object): Promise<T> {
  const res = (await request.put(url, data)) as unknown as ApiResult<T>
  return res.data
}

export async function del<T = unknown>(url: string): Promise<T> {
  const res = (await request.delete(url)) as unknown as ApiResult<T>
  return res.data
}

export default request
