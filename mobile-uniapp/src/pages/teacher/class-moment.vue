<template>
  <view class="page-wrap">
    <text class="page-title">课堂瞬间</text>
    <text class="page-sub">发布课堂花絮，家长端实时可见</text>

    <!-- 发布表单 -->
    <view class="form-card">
      <text class="form-label">班级</text>
      <picker
        mode="selector"
        :range="classLabels"
        :value="classIndex"
        @change="onClassChange"
      >
        <view class="picker-field">{{ classLabels[classIndex] || '请选择班级' }}</view>
      </picker>

      <text class="form-label">关联课次（可选）</text>
      <picker
        mode="selector"
        :range="lessonLabels"
        :value="lessonIndex"
        @change="e => lessonIndex = Number(e.detail.value)"
      >
        <view class="picker-field">{{ lessonLabels[lessonIndex] }}</view>
      </picker>

      <text class="form-label">正文</text>
      <textarea
        v-model="content"
        class="moment-textarea"
        maxlength="500"
        placeholder="分享今天课堂上的精彩表现..."
      />

      <text class="form-label">图片（最多 9 张）</text>
      <view class="upload-grid">
        <view v-for="(img, i) in images" :key="i" class="upload-cell">
          <image :src="img.local" mode="aspectFill" class="upload-image" />
          <text class="upload-remove" @click="removeImage(i)">×</text>
        </view>
        <view v-if="images.length < 9" class="upload-add" @click="chooseImages">＋</view>
      </view>

      <button class="btn-primary publish-btn" :disabled="submitting" @click="publish">
        {{ submitting ? '发布中...' : '发布课堂瞬间' }}
      </button>
    </view>

    <!-- 我发布的瞬间 -->
    <text class="section-title">我发布的</text>
    <view v-if="moments.length === 0 && !hasMore && !loadingMoments" class="empty-state"><text>暂无发布记录</text></view>
    <view v-else>
      <view v-for="m in moments" :key="m.id" class="moment-item">
        <view class="moment-head">
          <text class="moment-class">{{ m.className || ('班级' + m.classId) }}</text>
          <text class="tag" :class="m.status === 2 ? 'tag-muted' : 'tag-success'">
            {{ m.status === 2 ? '已隐藏' : '正常' }}
          </text>
        </view>
        <text v-if="m.content" class="moment-content">{{ m.content }}</text>
        <view class="moment-foot">
          <text class="moment-meta">{{ fmtTime(m.createTime) }} · {{ imageCount(m) }} 张图</text>
          <text v-if="m.status !== 2" class="moment-hide" @click="hideMoment(m)">隐藏</text>
        </view>
      </view>
    </view>

    <view v-if="hasMore" class="list-end" @click="loadMoreMoments">
      <text>{{ loadingMoments ? '加载中...' : '上拉加载更多' }}</text>
    </view>
    <view v-else-if="moments.length > 0" class="list-end">
      <text>没有更多了</text>
    </view>
  </view>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { onReachBottom } from '@dcloudio/uni-app'
import { api, uploadFile } from '@/utils/request'
import { getErrorMessage } from '@/utils/error'
import { fetchAllPages, useInfiniteList } from '@/utils/pagination'

const PAGE_SIZE = 20
const classes = ref([])
const classIndex = ref(0)
const lessonIndex = ref(0)
const content = ref('')
const images = ref([])
const submitting = ref(false)

const {
  list: moments,
  hasMore,
  loading: loadingMoments,
  reset: resetMoments,
  loadMore: loadMoreMomentsPage,
} = useInfiniteList(async ({ pageNum, pageSize }) => {
  const res = await api({ url: `/api/teacher/moments?pageNum=${pageNum}&pageSize=${pageSize}` })
  return res.data || { records: [], total: 0 }
}, { pageSize: PAGE_SIZE })

// 客户端幂等键：同一 token 重试不会重复发布；发布成功后换新 token
let clientToken = newToken()

function newToken() {
  return `moment-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

const classLabels = computed(() => classes.value.map(c =>
  `${c.className || ('班级' + c.classId)}${c.courseName ? ' · ' + c.courseName : ''}`))

const lessonLabels = computed(() => {
  const current = classes.value[classIndex.value]
  if (!current || !current.lessons) return ['不关联课次']
  return ['不关联课次', ...current.lessons.map(l =>
    `${l.lessonDate || ''} ${String(l.startTime || '').slice(0, 5)}-${String(l.endTime || '').slice(0, 5)}`)]
})

function onClassChange(e) {
  classIndex.value = Number(e.detail.value)
  lessonIndex.value = 0
}

function fmtTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(0, 16)
}

function imageCount(m) {
  try {
    const list = m.imageUrls ? JSON.parse(m.imageUrls) : []
    return Array.isArray(list) ? list.length : 0
  } catch (e) {
    return 0
  }
}

async function loadClasses() {
  try {
    // 班级/课次选择器需要完整数据，逐页拉全避免 pageSize 上限截断
    const rows = await fetchAllPages(async ({ pageNum, pageSize }) => {
      const res = await api({ url: `/api/teacher/lessons?pageNum=${pageNum}&pageSize=${pageSize}` })
      return res.data || { records: [], total: 0 }
    })
    const map = new Map()
    for (const l of rows) {
      if (!map.has(l.classId)) {
        map.set(l.classId, {
          classId: l.classId,
          className: l.className || ('班级' + l.classId),
          courseName: l.courseName || '',
          lessons: []
        })
      }
      map.get(l.classId).lessons.push(l)
    }
    classes.value = Array.from(map.values())
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载班级失败'), icon: 'none' })
  }
}

async function loadMoments() {
  try {
    await resetMoments()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载发布记录失败'), icon: 'none' })
  }
}

async function loadMoreMoments() {
  if (!hasMore.value || loadingMoments.value) return
  try {
    await loadMoreMomentsPage()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '加载发布记录失败'), icon: 'none' })
  }
}

function chooseImages() {
  uni.chooseImage({
    count: 9 - images.value.length,
    success: async (result) => {
      const paths = result.tempFilePaths || []
      for (const path of paths) {
        if (images.value.length >= 9) break
        const item = { local: path, url: '' }
        images.value.push(item)
        try {
          item.url = await uploadFile(path)
        } catch (e) {
          // uploadFile 已弹过错误提示，移除上传失败项
          images.value = images.value.filter(x => x !== item)
        }
      }
    }
  })
}

function removeImage(index) {
  images.value.splice(index, 1)
}

async function publish() {
  if (submitting.value) return
  const current = classes.value[classIndex.value]
  if (!current) return uni.showToast({ title: '请选择班级', icon: 'none' })
  const urls = images.value.map(i => i.url).filter(Boolean)
  if (!content.value.trim() && urls.length === 0) {
    return uni.showToast({ title: '请填写正文或上传图片', icon: 'none' })
  }
  if (images.value.some(i => !i.url)) {
    return uni.showToast({ title: '图片上传中，请稍候', icon: 'none' })
  }
  const lesson = lessonIndex.value > 0 ? current.lessons[lessonIndex.value - 1] : null
  submitting.value = true
  try {
    await api({
      url: '/api/teacher/moments',
      method: 'POST',
      data: {
        classId: current.classId,
        lessonId: lesson ? lesson.id : null,
        content: content.value.trim() || null,
        imageUrls: urls.length ? urls : null,
        clientToken
      }
    })
    uni.showToast({ title: '发布成功', icon: 'success' })
    clientToken = newToken()
    content.value = ''
    images.value = []
    lessonIndex.value = 0
    await loadMoments()
  } catch (e) {
    if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '发布失败'), icon: 'none' })
  } finally {
    submitting.value = false
  }
}

function hideMoment(moment) {
  uni.showModal({
    title: '隐藏瞬间',
    content: '隐藏后家长将不再看到该瞬间，确定继续？',
    success: async (res) => {
      if (!res.confirm) return
      try {
        await api({ url: `/api/teacher/moments/${moment.id}`, method: 'DELETE' })
        uni.showToast({ title: '已隐藏', icon: 'success' })
        await loadMoments()
      } catch (e) {
        if (!e || !e._handled) uni.showToast({ title: getErrorMessage(e, '操作失败'), icon: 'none' })
      }
    }
  })
}

onMounted(() => {
  loadClasses()
  loadMoments()
})
onReachBottom(loadMoreMoments)
</script>

<style scoped>
@import '@/styles/content.css';

.page-sub { font-size: 24rpx; color: #8C7E74; }

.form-card {
  margin: 16rpx 24rpx;
  padding: 24rpx;
  background: #FFFFFF;
  border-radius: 20rpx;
  box-shadow: 0 4rpx 16rpx rgba(14, 116, 144, 0.06);
}
.form-label { display: block; margin-top: 18rpx; font-size: 24rpx; color: #8C7E74; }
.form-label:first-child { margin-top: 0; }
.picker-field {
  margin-top: 8rpx;
  padding: 18rpx 20rpx;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 27rpx;
  color: #2D2A26;
}
.moment-textarea {
  width: 100%;
  min-height: 180rpx;
  margin-top: 8rpx;
  padding: 18rpx;
  box-sizing: border-box;
  background: #F7F5F2;
  border-radius: 10rpx;
  font-size: 27rpx;
  color: #2D2A26;
}
.upload-grid { display: grid; grid-template-columns: repeat(3, 200rpx); gap: 12rpx; margin-top: 12rpx; }
.upload-cell, .upload-add {
  width: 200rpx; height: 200rpx; border-radius: 10rpx; overflow: hidden; position: relative;
}
.upload-cell { background: #F0EEEB; }
.upload-image { width: 200rpx; height: 200rpx; display: block; }
.upload-remove {
  position: absolute; top: 4rpx; right: 4rpx;
  width: 36rpx; height: 36rpx; line-height: 34rpx; text-align: center;
  background: rgba(0, 0, 0, 0.55); color: #FFF; border-radius: 50%; font-size: 28rpx;
}
.upload-add {
  display: flex; align-items: center; justify-content: center;
  background: #F7F5F2; color: #B7ABA1; font-size: 56rpx; border: 2rpx dashed #DDD5CE;
}
.publish-btn { margin-top: 24rpx; }

.section-title {
  display: block; margin: 28rpx 24rpx 8rpx; font-size: 28rpx; font-weight: 600; color: #2D2A26;
}
.moment-item {
  margin: 12rpx 24rpx; padding: 20rpx 24rpx;
  background: #FFFFFF; border-radius: 16rpx;
}
.moment-head { display: flex; justify-content: space-between; align-items: center; }
.moment-class { font-size: 27rpx; font-weight: 600; color: #0E7490; }
.moment-content { display: block; margin-top: 10rpx; font-size: 26rpx; color: #3A3531; line-height: 1.5; }
.moment-foot { display: flex; justify-content: space-between; align-items: center; margin-top: 12rpx; }
.moment-meta { font-size: 22rpx; color: #A89C93; }
.moment-hide { font-size: 24rpx; color: #E11D48; }

.list-end {
  text-align: center;
  padding: 24rpx 0 40rpx;
  font-size: 22rpx;
  color: #B8ADA4;
}
</style>
