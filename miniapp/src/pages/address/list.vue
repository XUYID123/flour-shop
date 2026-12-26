<template>
  <view class="addr-page">
    <view v-for="addr in addresses" :key="addr.addressId" class="addr-card" @tap="onSelect(addr)">
      <view class="addr-top">
        <text class="receiver">{{ addr.receiver }}</text>
        <text class="phone">{{ maskPhone(addr.phone) }}</text>
        <text v-if="addr.isDefault" class="default-tag">默认</text>
      </view>
      <text class="detail">[{{ addr.regionCode }}] {{ addr.detail }}</text>
      <view class="addr-actions" @tap.stop>
        <text class="act" @tap="setDefault(addr)">设为默认</text>
        <text class="act" @tap="openEdit(addr)">编辑</text>
        <text class="act danger" @tap="remove(addr)">删除</text>
      </view>
    </view>

    <view v-if="!loading && addresses.length === 0" class="empty">暂无收货地址</view>

    <button class="btn-add" @tap="openCreate">新增收货地址</button>

    <view v-if="showForm" class="modal-mask" @tap="showForm = false">
      <view class="modal-body" @tap.stop>
        <text class="modal-title">{{ editingId ? '编辑地址' : '新增地址' }}</text>
        <input v-model="form.receiver" class="input" placeholder="收货人姓名" maxlength="50" />
        <input v-model="form.phone" class="input" placeholder="手机号（11位）" maxlength="11" />
        <input v-model="form.regionCode" class="input" placeholder="行政区划码（6位，如 310115）" maxlength="6" />
        <textarea v-model="form.detail" class="textarea" placeholder="详细街道门牌地址" maxlength="200" />
        <view class="switch-row">
          <text>设为默认地址</text>
          <switch :checked="form.isDefault" @change="onDefaultChange" />
        </view>
        <view class="modal-actions">
          <button class="btn-cancel" @tap="showForm = false">取消</button>
          <button class="btn-save" :loading="saving" @tap="save">保存</button>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createAddress, deleteAddress, listAddresses, updateAddress } from '@/api/address'
import { maskPhone } from '@/utils/format'
import type { AddressInput, AddressVO } from '@/types/domain'

const addresses = ref<AddressVO[]>([])
const selectMode = ref(false)
const loading = ref(false)
const showForm = ref(false)
const saving = ref(false)
const editingId = ref('')

const form = reactive<AddressInput>({
  receiver: '',
  phone: '',
  regionCode: '310115',
  detail: '',
  isDefault: false
})

async function fetchList() {
  loading.value = true
  try {
    addresses.value = await listAddresses()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = ''
  form.receiver = ''
  form.phone = ''
  form.regionCode = '310115'
  form.detail = ''
  form.isDefault = addresses.value.length === 0
  showForm.value = true
}

function openEdit(addr: AddressVO) {
  editingId.value = addr.addressId
  form.receiver = addr.receiver
  form.phone = addr.phone
  form.regionCode = addr.regionCode
  form.detail = addr.detail
  form.isDefault = addr.isDefault
  showForm.value = true
}

function onDefaultChange(e: unknown) {
  const detail = (e as { detail?: { value?: boolean } })?.detail
  form.isDefault = Boolean(detail?.value)
}

async function save() {
  if (!form.receiver.trim() || !/^1[3-9][0-9]{9}$/.test(form.phone) || !/^[0-9]{6}$/.test(form.regionCode) || !form.detail.trim()) {
    uni.showToast({ title: '请填写完整的姓名/手机号/6位区码/地址', icon: 'none' })
    return
  }
  saving.value = true
  try {
    const payload: AddressInput = {
      receiver: form.receiver.trim(),
      phone: form.phone.trim(),
      regionCode: form.regionCode.trim(),
      detail: form.detail.trim(),
      isDefault: form.isDefault
    }
    if (editingId.value) {
      await updateAddress(editingId.value, payload)
    } else {
      await createAddress(payload)
    }
    showForm.value = false
    await fetchList()
  } finally {
    saving.value = false
  }
}

async function setDefault(addr: AddressVO) {
  if (addr.isDefault) {
    return
  }
  await updateAddress(addr.addressId, {
    receiver: addr.receiver,
    phone: addr.phone,
    regionCode: addr.regionCode,
    detail: addr.detail,
    isDefault: true
  })
  await fetchList()
}

async function remove(addr: AddressVO) {
  uni.showModal({
    title: '删除地址',
    content: '确认删除这条收货地址吗？',
    success: async (res) => {
      if (!res.confirm) {
        return
      }
      await deleteAddress(addr.addressId)
      await fetchList()
    }
  })
}

function onSelect(addr: AddressVO) {
  if (!selectMode.value) {
    return
  }
  uni.setStorageSync('flour_selected_address_id', addr.addressId)
  uni.navigateBack()
}

onLoad((query) => {
  selectMode.value = query?.mode === 'select'
  fetchList()
})
</script>

<style lang="scss" scoped>
.addr-page {
  min-height: 100vh;
  padding: 20rpx 24rpx 140rpx;
}

.addr-card {
  margin-bottom: 18rpx;
  padding: 24rpx;
  border-radius: 18rpx;
  background: $color-surface;
  border: 1rpx solid $color-border;
}

.addr-top {
  display: flex;
  align-items: center;
  gap: 16rpx;
}

.receiver {
  font-size: 30rpx;
  font-weight: 600;
}

.phone {
  font-size: 26rpx;
  color: $color-text-muted;
}

.default-tag {
  padding: 2rpx 12rpx;
  border-radius: 8rpx;
  background: #f3e4cd;
  color: $color-primary-dark;
  font-size: 22rpx;
}

.detail {
  display: block;
  margin-top: 10rpx;
  font-size: 26rpx;
  color: $color-text;
}

.addr-actions {
  display: flex;
  justify-content: flex-end;
  gap: 28rpx;
  margin-top: 16rpx;
  padding-top: 14rpx;
  border-top: 1rpx solid $color-bg;
}

.act {
  font-size: 24rpx;
  color: $color-primary-dark;

  &.danger {
    color: $color-danger;
  }
}

.empty {
  text-align: center;
  padding: 80rpx 0;
  color: $color-text-muted;
}

.btn-add {
  position: fixed;
  left: 24rpx;
  right: 24rpx;
  bottom: 28rpx;
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  background: $color-primary;
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 600;
}

.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: flex-end;
  z-index: 99;
}

.modal-body {
  width: 100%;
  background: $color-surface;
  border-radius: 24rpx 24rpx 0 0;
  padding: 32rpx 28rpx 40rpx;
}

.modal-title {
  display: block;
  font-size: 32rpx;
  font-weight: 700;
  margin-bottom: 24rpx;
}

.input,
.textarea {
  width: 100%;
  background: $color-bg;
  border: 1rpx solid $color-border;
  border-radius: 12rpx;
  padding: 16rpx 20rpx;
  margin-bottom: 16rpx;
  font-size: 26rpx;
}

.input {
  height: 76rpx;
}

.textarea {
  height: 120rpx;
}

.switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 10rpx 0 24rpx;
  font-size: 26rpx;
}

.modal-actions {
  display: flex;
  gap: 18rpx;
}

.btn-cancel,
.btn-save {
  flex: 1;
  height: 78rpx;
  line-height: 78rpx;
  border-radius: 39rpx;
  font-size: 28rpx;
}

.btn-cancel {
  background: $color-bg;
  color: $color-text;
}

.btn-save {
  background: $color-primary;
  color: #ffffff;
}
</style>
