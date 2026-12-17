<template>
  <view class="page-wrap">
    <!-- 票据卡片 -->
    <view v-if="receipt" class="receipt-card" :class="{ voided: isVoided }">
      <!-- 作废水印角标 -->
      <view v-if="isVoided" class="void-stamp"><text class="void-text">已作废</text></view>

      <!-- 机构抬头 -->
      <view class="receipt-header">
        <text class="receipt-org">{{ receipt.orgName || '机构电子收据' }}</text>
        <text v-if="receipt.campus" class="receipt-campus">{{ receipt.campus }}</text>
        <text class="receipt-title">电子缴费收据</text>
      </view>

      <!-- 收据编号 -->
      <view class="receipt-no-row" @click="copyReceiptNo">
        <text class="receipt-no-label">收据编号</text>
        <text class="receipt-no-value">{{ receipt.receiptNo || ('-' + receipt.paymentNo) }}</text>
        <text class="receipt-copy">复制</text>
      </view>

      <!-- 明细表格 -->
      <view class="receipt-table">
        <view class="receipt-row">
          <text class="row-label">学员姓名</text>
          <text class="row-value">{{ receipt.studentName || '-' }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">课程名称</text>
          <text class="row-value">{{ receipt.courseName || '-' }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">缴费类型</text>
          <text class="row-value">{{ receipt.payCategoryText || '-' }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">购买课时</text>
          <text class="row-value">{{ purchasedLessons }} 课时</text>
        </view>
        <view class="receipt-row" v-if="Number(receipt.bonusLessons) > 0">
          <text class="row-label">赠送课时</text>
          <text class="row-value">{{ receipt.bonusLessons }} 课时</text>
        </view>
        <view class="receipt-row" v-if="receipt.originalAmount != null">
          <text class="row-label">课程原价</text>
          <text class="row-value">¥{{ formatMoney(receipt.originalAmount) }}</text>
        </view>
        <view class="receipt-row" v-if="Number(receipt.discountAmount) > 0">
          <text class="row-label">优惠合计</text>
          <text class="row-value discount">-¥{{ formatMoney(receipt.discountAmount) }}</text>
        </view>
        <view class="receipt-row" v-if="receipt.packageName">
          <text class="row-label">课时包</text>
          <text class="row-value">{{ receipt.packageName }}</text>
        </view>
        <view class="receipt-row" v-if="receipt.promotionName">
          <text class="row-label">优惠券</text>
          <text class="row-value">{{ receipt.promotionName }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">课时单价</text>
          <text class="row-value">¥{{ formatMoney(receipt.unitPrice) }}</text>
        </view>
        <view class="receipt-row amount-row">
          <text class="row-label">实付金额</text>
          <text class="row-amount">¥{{ formatMoney(receipt.amount) }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">支付方式</text>
          <text class="row-value">{{ receipt.payTypeText || '-' }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">缴费时间</text>
          <text class="row-value">{{ fmtTime(receipt.payTime) }}</text>
        </view>
        <view class="receipt-row">
          <text class="row-label">收据状态</text>
          <text class="row-value" :class="isVoided ? 'status-void' : 'status-valid'">
            {{ isVoided ? '已全额退费作废' : '有效' }}
          </text>
        </view>
      </view>

      <!-- 机构信息脚注 -->
      <view class="receipt-footer">
        <text v-if="receipt.address" class="footer-line">地址：{{ receipt.address }}</text>
        <text v-if="receipt.contactPhone" class="footer-line">电话：{{ receipt.contactPhone }}</text>
        <text class="footer-line footer-note">本收据为机构系统生成的电子凭证</text>
      </view>

      <!-- 电子章 -->
      <view class="e-stamp">
        <text class="e-stamp-text">电子收据专用章</text>
      </view>
    </view>

    <!-- 保存 / 分享引导（使用现有浏览器能力，无新依赖） -->
    <view v-if="receipt" class="save-guide">
      <text class="guide-title">保存与分享</text>
      <!-- #ifdef H5 -->
      <text class="guide-text">长按收据可保存图片；也可使用浏览器「打印 → 另存为 PDF」保存，或复制页面链接分享给家人。</text>
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <text class="guide-text">请长按收据卡片保存图片，或使用系统分享功能发送给家人。</text>
      <!-- #endif -->
      <view class="guide-actions">
        <button class="btn-secondary guide-btn" @click="copyShareLink">复制链接分享</button>
        <button class="btn-primary guide-btn" @click="saveReceipt">保存 / 导出 PDF</button>
      </view>
    </view>

    <view v-if="loadFailed" class="empty-state"><text>{{ loadFailed }}</text></view>

    <!-- 复制成功提示由 showToast 展示 -->
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { api } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'

const receipt = ref(null)
const loadFailed = ref('')
const paymentId = ref(null)

const isVoided = computed(() => receipt.value && receipt.value.status === 'INVALID')
/** 购买课时 = 授予总课时 - 赠送课时（V23 前 bonus=0，等价原值） */
const purchasedLessons = computed(() => {
  if (!receipt.value) return 0
  return Math.max(0, Number(receipt.value.lessonCount || 0) - Number(receipt.value.bonusLessons || 0))
})

function formatMoney(v) {
  if (v === null || v === undefined || v === '') return '--'
  return Number(v).toFixed(2)
}

function fmtTime(t) {
  if (!t) return '-'
  return String(t).replace('T', ' ').slice(0, 16)
}

async function copyReceiptNo() {
  const no = receipt.value && (receipt.value.receiptNo || String(receipt.value.paymentNo))
  if (!no) return
  try {
    uni.setClipboardData({ data: no, success: () => uni.showToast({ title: '收据编号已复制', icon: 'success' }) })
  } catch (e) {
    uni.showToast({ title: '复制失败', icon: 'none' })
  }
}

function copyShareLink() {
  let link = ''
  // #ifdef H5
  link = window.location.href
  // #endif
  if (!link) {
    uni.showToast({ title: '请使用系统分享功能', icon: 'none' })
    return
  }
  uni.setClipboardData({
    data: link,
    success: () => uni.showToast({ title: '链接已复制', icon: 'success' })
  })
}

function saveReceipt() {
  // #ifdef H5
  window.print()
  // #endif
  // #ifndef H5
  uni.showToast({ title: '请长按收据保存图片', icon: 'none' })
  // #endif
}

async function loadData() {
  if (!paymentId.value || !Number.isFinite(paymentId.value) || paymentId.value <= 0) {
    loadFailed.value = '缺少有效的缴费单编号'
    return
  }
  try {
    const r = await api({ url: `/api/finance/parent/payments/${paymentId.value}/receipt` })
    receipt.value = r.data || null
  } catch (e) {
    loadFailed.value = getErrorMessage(e, '收据加载失败')
  }
}

onLoad((query) => {
  paymentId.value = query.paymentId ? Number(query.paymentId) : null
  loadData()
})
</script>

<style scoped>
@import '@/styles/content.css';

/* 票据卡片 */
.receipt-card {
  position: relative;
  overflow: hidden;
  margin: 24rpx;
  background: #FFFDF8;
  border: 1rpx solid #E8E0DA;
  border-radius: 16rpx;
  box-shadow: 0 6rpx 24rpx rgba(45, 42, 38, 0.08);
}

.receipt-header {
  padding: 40rpx 32rpx 16rpx;
  text-align: center;
  border-bottom: 2rpx dashed #D9CFC6;
}
.receipt-org { font-size: 34rpx; font-weight: 700; color: #2D2A26; display: block; }
.receipt-campus { font-size: 22rpx; color: #8C7E74; display: block; margin-top: 4rpx; }
.receipt-title {
  font-size: 28rpx; color: #0E7490; font-weight: 600;
  display: inline-block; margin-top: 16rpx;
  padding: 6rpx 28rpx; border: 1rpx solid #0E7490; border-radius: 999rpx;
}

.receipt-no-row {
  display: flex; align-items: center; gap: 12rpx;
  padding: 20rpx 32rpx;
  background: #F7F3EE;
  border-bottom: 2rpx dashed #D9CFC6;
}
.receipt-no-label { font-size: 24rpx; color: #8C7E74; }
.receipt-no-value { flex: 1; font-size: 26rpx; color: #2D2A26; font-weight: 700; font-family: monospace; }
.receipt-copy { font-size: 22rpx; color: #0E7490; padding: 4rpx 16rpx; border: 1rpx solid #0E7490; border-radius: 999rpx; }

.receipt-table { padding: 12rpx 32rpx; }
.receipt-row {
  display: flex; justify-content: space-between; align-items: baseline;
  padding: 14rpx 0;
  border-bottom: 1rpx solid #F5F0ED;
}
.receipt-row:last-child { border-bottom: none; }
.row-label { font-size: 24rpx; color: #8C7E74; }
.row-value { font-size: 26rpx; color: #2D2A26; font-weight: 500; text-align: right; }
.row-value.discount { color: #10B981; font-weight: 700; }
.amount-row { padding: 20rpx 0; }
.row-amount { font-size: 44rpx; color: #D97706; font-weight: 700; }
.status-valid { color: #10B981; font-weight: 700; }
.status-void { color: #DC2626; font-weight: 700; }

.receipt-footer { padding: 16rpx 32rpx 40rpx; }
.footer-line { font-size: 22rpx; color: #8C7E74; display: block; line-height: 1.8; }
.footer-note { color: #C4B8AE; margin-top: 8rpx; }

/* 电子章（CSS 圆形描边 + 半透明，右下角） */
.e-stamp {
  position: absolute;
  right: 32rpx;
  bottom: 56rpx;
  width: 200rpx;
  height: 200rpx;
  border: 6rpx solid rgba(225, 29, 72, 0.35);
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  transform: rotate(-18deg);
  pointer-events: none;
}
.e-stamp-text {
  font-size: 24rpx;
  color: rgba(225, 29, 72, 0.45);
  font-weight: 700;
  text-align: center;
}

/* 作废角标 + 水印 */
.receipt-card.voided { background: #FDF6F5; }
.void-stamp {
  position: absolute;
  top: 40rpx;
  right: -20rpx;
  transform: rotate(35deg);
  background: rgba(220, 38, 38, 0.85);
  padding: 8rpx 60rpx;
  z-index: 2;
}
.void-text { color: #FFF; font-size: 26rpx; font-weight: 700; letter-spacing: 6rpx; }

.save-guide {
  margin: 0 24rpx 32rpx;
  padding: 24rpx;
  background: #FFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(45, 42, 38, 0.06);
}
.guide-title { display: block; font-size: 28rpx; font-weight: 600; color: #2D2A26; }
.guide-text { display: block; margin-top: 10rpx; font-size: 23rpx; color: #8C7E74; line-height: 1.6; }
.guide-actions { display: flex; gap: 16rpx; margin-top: 20rpx; }
.guide-btn { flex: 1; margin: 0; font-size: 26rpx; }

.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 96rpx 0;
}
.empty-state text { font-size: 28rpx; color: #8C7E74; }
</style>
