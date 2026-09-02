import { get } from '@/utils/request'

export interface PageQuery {
  pageNum: number
  pageSize: number
  [key: string]: unknown
}

export interface PageResult<T> {
  total: number
  records: T[]
}

export function page<T>(url: string, params: PageQuery) {
  return get<PageResult<T>>(url, params)
}
