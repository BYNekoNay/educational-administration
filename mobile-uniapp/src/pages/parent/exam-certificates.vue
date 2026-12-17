<template>
  <view class="page-wrap">
    <StudentSwitcher ref="switcherRef" @change="onStudentChange" />
    <text class="page-title">考级与证书</text>
    <text class="page-sub">考级成绩与电子证书查询</text>

    <!-- 证书真伪校验（公开接口，仅返回脱敏信息） -->
    <view class="verify-card">
      <text class="verify-title">证书真伪校验</text>
      <text class="verify-sub">输入证书编号查询发证记录，仅展示脱敏信息</text>
      <view class="verify-row">
        <input
          v-model="verifyNo"
          class="verify-input"
          placeholder="请输入证书编号"
          maxlength="60"
        />
        <button class="btn-primary verify-btn" :disabled="verifying" @click="verifyCertificate()">
          {{ verifying ? '校验中...' : '校验' }}
        </button>
      </view>
      <view v-if="verifyResult" class="verify-result" :class="verifyResult.valid ? 'valid' : 'invalid'">
        <text class="verify-status">{{ verifyResult.valid ? '✓ 有效证书' : '✕ 无效证书' }}</text>
        <template v-if="verifyResult.valid">
          <text class="verify-line">学员：{{ verifyResult.studentName || '***' }}</text>
          <text class="verify-line">项目：{{ verifyResult.examName || '—' }}{{ verifyResult.levelName ? ' · ' + verifyResult.levelName : '' }}</text>
          <text class="verify-line">发证日期：{{ verifyResult.issueDate || '—' }}</text>
        </template>
        <text v-else class="verify-line">未查询到有效发证记录，请核对编号或联系机构。</text>
      </view>
      <text v-if="verifyError" class="verify-error">{{ verifyError }}</text>
    </view>

    <view v-if="!studentId" class="empty-state"><text>请先绑定学员</text></view>
    <template v-else>
      <view v-if="signups.length === 0" class="empty-state"><text>暂无考级记录</text></view>
      <view v-else class="cell-group">
        <view v-for="s in signups" :key="s.id" class="cell">
          <view class="cell-body">
            <view class="exam-head">
              <text class="exam-name">{{ s.examName || ('考级项目' + s.examId) }}</text>
              <text class="tag" :class="isRevoked(s) ? 'tag-revoked' : statusTagClass(s.status)">{{ isRevoked(s) ? '已撤销' : statusText(s.status) }}</text>
            </view>
            <text class="exam-meta">报名时间：{{ fmtTime(s.createTime) }}</text>
            <text v-if="s.score" class="exam-score">成绩：{{ s.score }}</text>
            <!-- 已发证：证书信息 + 预览/下载；撤销后明确展示已撤销并禁止继续使用 -->
            <view v-if="Number(s.status) === 3" class="cert-box" :class="{ revoked: isRevoked(s) }">
              <view v-if="isRevoked(s)" class="cert-row">
                <text class="cert-label">证书状态</text>
                <text class="cert-value cert-revoked">已撤销</text>
              </view>
              <view class="cert-row">
                <text class="cert-label">证书编号</text>
                <text class="cert-value">{{ s.certificateNo || '—' }}</text>
              </view>
              <view class="cert-row">
                <text class="cert-label">发证时间</text>
                <text class="cert-value">{{ fmtTime(s.certificateIssuedAt) || '—' }}</text>
              </view>
              <view v-if="!isRevoked(s)" class="cert-actions">
                <button v-if="s.certificateFileUrl" class="btn-secondary cert-btn" @click="previewCert(s)">在线预览</button>
                <button v-if="s.certificateFileUrl" class="btn-secondary cert-btn" @click="downloadCert(s)">下载证书</button>
                <button v-if="s.certificateNo" class="btn-secondary cert-btn" @click="verifySignup(s)">校验此证书</button>
              </view>
              <text v-else class="exam-hint cert-revoked">该证书已被机构撤销，原证书不再有效，如有疑问请联系机构。</text>
            </view>
            <text v-else-if="Number(s.status) === 2" class="exam-hint">成绩已录入，证书颁发后将在此展示</text>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { api, downloadProtectedFile, getCurrentStudentId } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import StudentSwitcher from '@/components/StudentSwitcher.vue'

const studentId = ref(getCurrentStudentId())
const signups = ref([])

const verifyNo = ref('')
const verifying = ref(false)
const verifyResult = ref(null)
const verifyError = ref('')

function onStudentChange(id) {
  studentId.value = id
  // 切换孩子先清空旧报名列表与核验结果：请求失败时不能把上一个孩子的证书挂在新孩子名下
  signups.value = []
  verifyNo.value = ''
  verifyResult.value = null
  verifyError.value = ''
  loadData()
}

function statusText(s) {
  return { 1: '已报名', 2: '已考试', 3: '已发证' }[Number(s) || 1] || '已报名'
}
function isRevoked(s) {
  return Number(s && s.status) === 3 && Number(s && s.certificateStatus) === 2
}
function statusTagClass(s) {
  return { 1: 'tag-info', 2: 'tag-warning', 3: 'tag-success' }[Number(s) || 1] || 'tag-info'
}
function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

async function verifyCertificate(certNo) {
  if (verifying.value) return
  const no = String(certNo || verifyNo.value || '').trim()
  verifyError.value = ''
  verifyResult.value = null
  if (!no) {
    verifyError.value = '请输入证书编号'
    return
  }
  verifyNo.value = no
  verifying.value = true
  try {
    const res = await api({ url: `/api/public/certificates/verify?certNo=${encodeURIComponent(no)}` })
    verifyResult.value = res.data || { valid: false, validStatus: '无效' }
  } catch (e) {
    if (!e || !e._handled) verifyError.value = getErrorMessage(e, '证书校验失败')
  } finally {
    verifying.value = false
  }
}

function verifySignup(signup) {
  if (!signup.certificateNo) {
    uni.showToast({ title: '该证书暂无编号，请在上方手动输入', icon: 'none' })
    return
  }
  verifyCertificate(signup.certificateNo)
}

async function loadData() {
  if (!studentId.value) return
  const sid = studentId.value
  try {
    const r = await api({ url: `/api/parent/students/${sid}/exams` })
    if (sid !== studentId.value) return
    signups.value = r.data || []
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载失败'), icon: 'none' })
  }
}

const blobRevokeTimers = new Map()

/** H5 端延迟释放 blob: URL；页面卸载时立即清定时器并释放，避免泄漏 */
function scheduleBlobRevoke(url, delay = 30000) {
  // #ifdef H5
  if (typeof url !== 'string' || !url.startsWith('blob:')) return
  const oldTimer = blobRevokeTimers.get(url)
  if (oldTimer) clearTimeout(oldTimer)
  const timer = window.setTimeout(() => {
    window.URL.revokeObjectURL(url)
    blobRevokeTimers.delete(url)
  }, delay)
  blobRevokeTimers.set(url, timer)
  // #endif
}

/** 在线预览：取受保护文件地址后用 uni.previewImage 展示（PDF 走下载） */
async function previewCert(signup) {
  try {
    const url = await downloadProtectedFile(signup.certificateFileUrl)
    if (!url) return uni.showToast({ title: '证书文件不存在', icon: 'none' })
    const isImage = /\.(png|jpe?g|gif|webp)$/i.test(signup.certificateFileUrl || '')
    if (isImage) {
      uni.previewImage({ urls: [url] })
      scheduleBlobRevoke(url)
    } else {
      // 非图片（PDF 等）H5 端直接打开预览地址
      // #ifdef H5
      window.open(url, '_blank')
      // H5 的 downloadProtectedFile 返回 blob: 地址：新标签页打开后延迟释放，避免每次预览泄漏文件内存
      scheduleBlobRevoke(url)
      // #endif
      // #ifndef H5
      uni.showToast({ title: '请在电脑端查看该格式证书', icon: 'none' })
      // #endif
    }
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '预览失败'), icon: 'none' })
  }
}

const downloadingId = ref(null)

/** 下载证书：H5 触发浏览器下载 */
async function downloadCert(signup) {
  if (downloadingId.value) return
  downloadingId.value = signup.id
  try {
    const url = await downloadProtectedFile(signup.certificateFileUrl)
    if (!url) return uni.showToast({ title: '证书文件不存在', icon: 'none' })
    // #ifdef H5
    const rawUrl = String(signup.certificateFileUrl || '').split('?')[0].split('#')[0]
    const extMatch = rawUrl.match(/\.([a-zA-Z0-9]{2,5})$/)
    const ext = extMatch ? `.${extMatch[1].toLowerCase()}` : '.pdf'
    const a = document.createElement('a')
    a.href = url
    a.download = `certificate-${signup.certificateNo || signup.id}${ext}`
    a.rel = 'noopener'
    document.body.appendChild(a)
    a.click()
    a.remove()
    // blob: 地址在下载触发后延迟释放，避免每次下载泄漏
    scheduleBlobRevoke(url)
    // #endif
    // #ifndef H5
    uni.showToast({ title: '小程序端请在证书预览中长按保存', icon: 'none' })
    // #endif
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '下载失败'), icon: 'none' })
  } finally {
    downloadingId.value = null
  }
}

onMounted(loadData)
onUnmounted(() => {
  // #ifdef H5
  blobRevokeTimers.forEach((timer, url) => {
    clearTimeout(timer)
    window.URL.revokeObjectURL(url)
  })
  blobRevokeTimers.clear()
  // #endif
})
const switcherRef = ref(null)
onShow(() => { switcherRef.value?.refresh?.() })
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.verify-card {
  margin: 8rpx 24rpx 20rpx;
  padding: 24rpx;
  background: #FFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.verify-title { display: block; font-size: 28rpx; font-weight: 600; color: #2D2A26; }
.verify-sub { display: block; margin-top: 6rpx; font-size: 22rpx; color: #8C7E74; }
.verify-row { display: flex; gap: 16rpx; align-items: center; margin-top: 16rpx; }
.verify-input {
  flex: 1;
  height: 88rpx;
  padding: 0 24rpx;
  box-sizing: border-box;
  background: #F5F0ED;
  border-radius: 12rpx;
  font-size: 26rpx;
  color: #2D2A26;
}
.verify-btn {
  width: 180rpx;
  flex-shrink: 0;
  margin: 0;
  font-size: 26rpx;
}
.verify-result {
  margin-top: 18rpx;
  padding: 20rpx;
  border-radius: 12rpx;
}
.verify-result.valid { background: #ECFDF5; border-left: 6rpx solid #10B981; }
.verify-result.invalid { background: #FEF2F2; border-left: 6rpx solid #DC2626; }
.verify-status { display: block; font-size: 27rpx; font-weight: 700; }
.verify-result.valid .verify-status { color: #059669; }
.verify-result.invalid .verify-status { color: #DC2626; }
.verify-line { display: block; margin-top: 6rpx; font-size: 24rpx; color: #4D4139; }
.verify-error { display: block; margin-top: 10rpx; font-size: 22rpx; color: #DC2626; }

.exam-head { display: flex; justify-content: space-between; align-items: center; }
.exam-name { font-size: 30rpx; font-weight: 600; color: #2D2A26; }
.exam-meta { font-size: 24rpx; color: #8C7E74; margin-top: 8rpx; display: block; }
.exam-score { font-size: 26rpx; color: #0E7490; font-weight: 600; margin-top: 8rpx; display: block; }
.exam-hint { font-size: 24rpx; color: #8C7E74; margin-top: 12rpx; display: block; }

.cert-box {
  margin-top: 16rpx; padding: 20rpx; border-radius: 8rpx;
  background: #E8F5E9; border-left: 6rpx solid #10B981;
}
.cert-row { display: flex; justify-content: space-between; padding: 4rpx 0; }
.cert-label { font-size: 24rpx; color: #4d6b52; }
.cert-value { font-size: 26rpx; color: #2D2A26; font-weight: 600; }
.cert-actions { display: flex; flex-wrap: wrap; gap: 16rpx; margin-top: 16rpx; }
.cert-btn { font-size: 26rpx; }
.tag-revoked { background: #FEE2E2; color: #B91C1C; }
.cert-box.revoked { background: #FEF2F2; border-left-color: #DC2626; }
.cert-box.revoked .cert-label { color: #7F1D1D; }
.cert-revoked { color: #B91C1C; font-weight: 700; }
</style>
