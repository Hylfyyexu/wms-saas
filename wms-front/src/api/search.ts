import { get } from '@/utils/request'

export interface SearchItem {
  id: number
  title: string
  subtitle: string
}

export interface SearchGroup {
  category: string
  label: string
  route: string
  items: SearchItem[]
}

export const searchApi = {
  /** 全局搜索：跨仓库/商品/订单/库位模糊匹配，返回分组结果 */
  quick: (keyword: string) => get<SearchGroup[]>('/search', { keyword })
}
