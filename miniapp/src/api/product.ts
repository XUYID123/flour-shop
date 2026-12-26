import { request } from '@/utils/request'
import type { CategoryItem, ProductDetail, ProductPage } from '@/types/domain'

export function listCategories(): Promise<CategoryItem[]> {
  return request<CategoryItem[]>({
    url: '/api/v1/categories',
    method: 'GET'
  })
}

export interface ProductQueryParams {
  categoryId?: string
  keyword?: string
  sort?: 'DEFAULT' | 'PRICE_ASC' | 'PRICE_DESC'
  page?: number
  size?: number
}

export function listProducts(params: ProductQueryParams): Promise<ProductPage> {
  return request<ProductPage>({
    url: '/api/v1/products',
    method: 'GET',
    params: {
      categoryId: params.categoryId,
      keyword: params.keyword,
      sort: params.sort,
      page: params.page ?? 1,
      size: params.size ?? 10
    }
  })
}

export function getProductDetail(productId: string): Promise<ProductDetail> {
  return request<ProductDetail>({
    url: `/api/v1/products/${encodeURIComponent(productId)}`,
    method: 'GET'
  })
}
