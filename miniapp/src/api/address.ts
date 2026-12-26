import { request } from '@/utils/request'
import type { AddressInput, AddressVO } from '@/types/domain'

export function listAddresses(): Promise<AddressVO[]> {
  return request<AddressVO[]>({
    url: '/api/v1/addresses',
    method: 'GET'
  })
}

export function createAddress(input: AddressInput): Promise<AddressVO> {
  return request<AddressVO>({
    url: '/api/v1/addresses',
    method: 'POST',
    data: { ...input }
  })
}

export function updateAddress(addressId: string, input: AddressInput): Promise<AddressVO> {
  return request<AddressVO>({
    url: `/api/v1/addresses/${encodeURIComponent(addressId)}`,
    method: 'PUT',
    data: { ...input }
  })
}

export function deleteAddress(addressId: string): Promise<void> {
  return request<void>({
    url: `/api/v1/addresses/${encodeURIComponent(addressId)}`,
    method: 'DELETE'
  })
}
