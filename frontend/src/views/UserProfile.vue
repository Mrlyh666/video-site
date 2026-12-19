<template>
  <div class="user-space" v-if="user">
    <!-- 头部区域 -->
    <div class="space-header">
      <div class="header-bg"></div>
      <div class="header-content">
        <div class="avatar-wrap">
          <el-avatar :size="120" :src="user.avatar" class="space-avatar" />
        </div>
        <div class="header-info">
          <div class="name-row">
            <h1 class="username">{{ user.username }}</h1>
            <el-button
              v-if="isOwner"
              type="primary"
              round
              size="small"
              @click="startEdit"
            >编辑资料</el-button>
            <div v-else class="action-buttons">
              <el-button
                :type="following ? 'default' : 'primary'"
                round
                size="small"
                @click="handleFollow"
              >{{ following ? '已关注' : '+ 关注' }}</el-button>
              <el-button type="primary" round size="small" @click="goMessages">私信</el-button>
            </div>
          </div>
          <p class="bio" v-if="!editing">{{ user.bio || '这个人很懒，什么都没写' }}</p>
          <div class="stats">
            <span class="stat-item">
              <strong>{{ totalVideos }}</strong> 投稿
            </span>
            <span class="stat-item">
              <strong>{{ fansCount }}</strong> 粉丝
            </span>
            <span class="stat-item">
              <strong>{{ followeeCount }}</strong> 关注
            </span>
            <span class="stat-item">
              <strong>{{ formatJoinDate(user.createdAt) }}</strong> 加入
            </span>
          </div>
        </div>
      </div>
    </div>

    <!-- 封禁提示：该账号已被封禁，发布的内容（视频/评论/弹幕）在处置期间不可见 -->
    <div v-if="user.isBanned === 1" class="banned-banner">
      <span class="banned-icon">⚠</span>
      该账号因违反社区规定已被封禁，发布的内容暂不可见
    </div>

    <!-- Tab 栏 -->
    <div class="tab-bar">
      <div
        v-for="tab in tabs"
        :key="tab.key"
        :class="['tab-item', { active: activeTab === tab.key }]"
        @click="activeTab = tab.key"
      >
        {{ tab.label }}
      </div>
    </div>

    <!-- 投稿视频 -->
    <div v-if="activeTab === 'videos'" class="video-section">
      <div v-if="videos.length === 0" class="empty-state">
        <div class="empty-icon">📹</div>
        <p v-if="isOwner">还没有投稿视频，<a href="#" @click.prevent="$router.push('/upload')">去投稿</a></p>
        <p v-else-if="user.isBanned === 1">该账号已被封禁，内容暂不可见</p>
        <p v-else>该用户还没有投稿视频</p>
      </div>
      <div v-else class="video-grid">
        <div v-for="video in videos" :key="video.id" class="video-card-wrap">
          <VideoCard
            :video="video"
          />
          <div v-if="isOwner" class="video-actions">
            <el-tooltip
              :disabled="!flipToPublicDisabledReason(video)"
              :content="flipToPublicDisabledReason(video)"
              placement="top"
            >
              <span>
                <el-button
                  v-if="video.visibility === 'PRIVATE'"
                  size="small"
                  type="primary"
                  plain
                  :disabled="!!flipToPublicDisabledReason(video)"
                  @click.stop="handleFlipVisibility(video)"
                >转公开</el-button>
                <el-button
                  v-else
                  size="small"
                  type="warning"
                  plain
                  @click.stop="handleFlipVisibility(video)"
                >设私密</el-button>
              </span>
            </el-tooltip>
            <el-button
              size="small"
              type="danger"
              plain
              @click.stop="handleDeleteVideo(video)"
            >撤下</el-button>
          </div>
        </div>
      </div>
      <div v-if="videos.length > 0" class="pagination-wrap">
        <el-pagination
          v-model:current-page="pageNum"
          :page-size="pageSize"
          :total="totalVideos"
          layout="prev, pager, next"
          @current-change="fetchVideos"
        />
      </div>
    </div>

    <!-- 私密 Tab（仅作者可见）：像合集一样给私密视频一个专属栏位 -->
    <div v-if="activeTab === 'private'" class="video-section">
      <div v-if="privateVideos.length === 0" class="empty-state">
        <div class="empty-icon">🔒</div>
        <p>没有私密视频，在投稿视频或播放页可把视频设为私密</p>
      </div>
      <template v-else>
        <p class="private-count">共 {{ privateTotal }} 个私密视频，仅自己可见</p>
        <div class="video-grid">
          <div v-for="video in privateVideos" :key="video.id" class="video-card-wrap">
            <VideoCard :video="video" />
            <div class="video-actions">
              <el-tooltip
                :disabled="!flipToPublicDisabledReason(video)"
                :content="flipToPublicDisabledReason(video)"
                placement="top"
              >
                <span>
                  <el-button
                    size="small"
                    type="primary"
                    plain
                    :disabled="!!flipToPublicDisabledReason(video)"
                    @click.stop="handleFlipVisibility(video)"
                  >转公开</el-button>
                </span>
              </el-tooltip>
              <el-button
                size="small"
                type="danger"
                plain
                @click.stop="handleDeleteVideo(video)"
              >撤下</el-button>
            </div>
          </div>
        </div>
        <div class="pagination-wrap">
          <el-pagination
            v-model:current-page="privatePageNum"
            :page-size="pageSize"
            :total="privateTotal"
            layout="prev, pager, next"
            @current-change="fetchPrivateVideos"
          />
        </div>
      </template>
    </div>

    <!-- 收藏 Tab -->
    <div v-if="activeTab === 'favorites'" class="video-section">
      <div v-if="collectGroups.length === 0" class="empty-state">
        <div class="empty-icon">⭐</div>
        <p>该用户还没有收藏任何视频</p>
      </div>
      <template v-else>
        <div class="collect-group-grid">
          <div v-for="g in collectGroups" :key="g.id" class="collect-group-card" @click="toggleGroup(g.id)">
            <div class="cg-name">{{ g.name }}</div>
            <div class="cg-count">{{ g.videoCount }} 个视频</div>
          </div>
        </div>
        <div v-if="activeGroup" class="group-videos">
          <h3 class="group-title">{{ activeGroup.name }} · {{ groupVideos.length }} 个视频</h3>
          <div class="video-grid">
            <VideoCard v-for="v in groupVideos" :key="v.id" :video="v" />
          </div>
          <div v-if="groupVideos.length === 0" class="empty-state"><p>该收藏夹暂无视频</p></div>
        </div>
      </template>
    </div>

    <!-- 合集 Tab -->
    <div v-if="activeTab === 'collections'" class="video-section">
      <div v-if="collections.length === 0" class="empty-state">
        <div class="empty-icon">📦</div>
        <p v-if="isOwner">还没有创建合集</p>
        <p v-else>该用户还没有创建合集</p>
      </div>
      <div v-else class="collect-group-grid">
        <div
          v-for="c in collections"
          :key="c.id"
          class="collect-group-card"
          @click="goCollection(c.id)"
        >
          <div class="cg-name">{{ c.name }}</div>
          <div v-if="c.description" class="cg-desc">{{ c.description }}</div>
          <div class="cg-count">{{ c.videoCount }} 个视频</div>
          <!-- 拥有者：编辑 / 删除（@click.stop 防止触发卡片跳转） -->
          <div v-if="isOwner" class="cg-actions">
            <button type="button" class="cg-action" title="编辑合集" @click.stop="openEditDialog(c)">✎</button>
            <button type="button" class="cg-action cg-action-danger" title="删除合集" @click.stop="confirmDeleteCollection(c)">🗑</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 关注 Tab -->
    <div v-if="activeTab === 'following'" class="video-section">
      <div v-if="followingList.length === 0" class="empty-state">
        <div class="empty-icon">👥</div>
        <p>该用户还没有关注任何人</p>
      </div>
      <div v-else class="user-list">
        <div v-for="u in followingList" :key="u.userId" class="user-item" @click="goUser(u.userId)">
          <el-avatar :size="40" :src="u.avatar">
            <template v-if="!u.avatar">{{ (u.username || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="user-item-info">
            <div class="user-item-name">{{ u.username }}</div>
            <div class="user-item-counts">{{ u.fansCount }} 粉丝 · {{ u.followeeCount }} 关注</div>
          </div>
        </div>
      </div>
    </div>

    <!-- 粉丝 Tab -->
    <div v-if="activeTab === 'followers'" class="video-section">
      <div v-if="followersList.length === 0" class="empty-state">
        <div class="empty-icon">👥</div>
        <p>该用户还没有任何粉丝</p>
      </div>
      <div v-else class="user-list">
        <div v-for="u in followersList" :key="u.userId" class="user-item" @click="goUser(u.userId)">
          <el-avatar :size="40" :src="u.avatar">
            <template v-if="!u.avatar">{{ (u.username || '?').charAt(0).toUpperCase() }}</template>
          </el-avatar>
          <div class="user-item-info">
            <div class="user-item-name">{{ u.username }}</div>
            <div class="user-item-counts">{{ u.fansCount }} 粉丝 · {{ u.followeeCount }} 关注</div>
          </div>
        </div>
      </div>
    </div>

    <!-- 编辑资料弹窗 -->
    <el-dialog v-model="editing" title="编辑资料" width="500px" :close-on-click-modal="false">
      <el-form label-width="80px">
        <el-form-item label="头像">
          <div class="avatar-edit-section">
            <el-tabs v-model="avatarTab">
              <el-tab-pane label="上传照片" name="upload">
                <el-upload
                  :show-file-list="false"
                  :auto-upload="true"
                  :http-request="handleAvatarUpload"
                  :before-upload="beforeAvatarUpload"
                  accept="image/*"
                >
                  <div class="avatar-upload-area">
                    <el-avatar :size="64" :src="editForm.avatar" />
                    <div class="upload-hint">点击上传新头像</div>
                  </div>
                </el-upload>
              </el-tab-pane>
              <el-tab-pane label="链接输入" name="url">
                <el-input
                  v-model="editForm.avatar"
                  placeholder="https://example.com/avatar.png"
                  clearable
                />
              </el-tab-pane>
            </el-tabs>
            <div class="avatar-preview">
              <el-avatar :size="64" :src="editForm.avatar" />
              <span class="preview-label">预览</span>
            </div>
          </div>
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="editForm.bio" type="textarea" :rows="4" placeholder="介绍一下自己..." />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="saveProfile">保存</el-button>
          <el-button @click="editing = false">取消</el-button>
        </el-form-item>
      </el-form>
    </el-dialog>

    <!-- 编辑合集（仅拥有者） -->
    <el-dialog
      v-model="editCollectionVisible"
      title="编辑合集"
      width="440px"
      :close-on-click-modal="false"
    >
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="合集名称">
          <el-input
            v-model="collectionForm.name"
            maxlength="100"
            show-word-limit
            placeholder="例如：Vue 3 从入门到实战"
          />
        </el-form-item>
        <el-form-item label="合集简介（可选）">
          <el-input
            v-model="collectionForm.description"
            type="textarea"
            :rows="3"
            maxlength="2000"
            placeholder="这个合集主要讲什么"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editCollectionVisible = false">取消</el-button>
        <el-button type="primary" :loading="collectionSaving" @click="saveCollection">保存</el-button>
      </template>
    </el-dialog>
  </div>
  <div v-else class="loading">
    <el-skeleton :rows="5" animated />
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '../api/request'
import { useUserStore } from '../stores/user'
import VideoCard from '../components/VideoCard.vue'
import * as social from '../api/social'
import * as collectionApi from '../api/collection'
import { deleteVideo, flipVisibility } from '../api/video'
import { flipToPublicDisabledReason } from '../utils/visibility'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const user = ref(null)
const videos = ref([])
const totalVideos = ref(0)
const pageNum = ref(1)
const pageSize = ref(12)
// 私密 Tab（仅作者）：独立分页，切到该页时才拉取
const privateVideos = ref([])
const privateTotal = ref(0)
const privatePageNum = ref(1)
const editing = ref(false)
const avatarTab = ref('upload')
const editForm = reactive({
  avatar: '',
  bio: ''
})

const activeTab = ref('videos')

const isOwner = computed(() => userStore.userId === Number(route.params.id))

// 「私密」标签页仅作者可见（ch29）：像合集一样给私密视频一个专属栏位
const tabs = computed(() => {
  const base = [
    { key: 'videos', label: '投稿视频' },
    { key: 'favorites', label: '收藏' },
    { key: 'collections', label: '合集' },
    { key: 'following', label: '关注' },
    { key: 'followers', label: '粉丝' },
  ]
  if (isOwner.value) base.splice(1, 0, { key: 'private', label: '私密' })
  return base
})

// 关注状态与计数
const following = ref(false)
const fansCount = ref(0)
const followeeCount = ref(0)

// 收藏 Tab
const collectGroups = ref([])
const activeGroup = ref(null)
const groupVideos = ref([])

// 合集 Tab
const collections = ref([])

// 关注/粉丝列表
const followingList = ref([])
const followersList = ref([])

async function fetchUser() {
  try {
    const res = await request.get(`/users/${route.params.id}`)
    user.value = res.data
  } catch (err) {
    ElMessage.error(err.message || '获取用户信息失败')
  }
}

async function fetchVideos() {
  try {
    const res = await request.get(`/users/${route.params.id}/videos`, {
      params: { pageNum: pageNum.value, pageSize: pageSize.value }
    })
    videos.value = res.data.records || []
    totalVideos.value = res.data.total || 0
  } catch (err) {
    videos.value = []
    totalVideos.value = 0
  }
}

// ===== 私密 Tab（ch29：仅作者，visibility=PRIVATE 由后端过滤，非作者传参会被忽略） =====
async function fetchPrivateVideos() {
  try {
    const res = await request.get(`/users/${route.params.id}/videos`, {
      params: { pageNum: privatePageNum.value, pageSize: pageSize.value, visibility: 'PRIVATE' }
    })
    privateVideos.value = res.data.records || []
    privateTotal.value = res.data.total || 0
  } catch (err) {
    privateVideos.value = []
    privateTotal.value = 0
  }
}

// ===== 撤下视频 =====
async function handleDeleteVideo(video) {
  try {
    await ElMessageBox.confirm(
      `确定要撤下「${video.title}」吗？撤下后视频将不再对外展示。`,
      '撤下视频',
      { type: 'warning', confirmButtonText: '确认撤下', cancelButtonText: '取消' }
    )
  } catch {
    return // 用户取消
  }
  try {
    await deleteVideo(video.id)
    ElMessage.success('视频已撤下')
    // 刷新列表：如果当前页删空了且 pageNum>1，回退一页
    if (videos.value.length === 1 && pageNum.value > 1) {
      pageNum.value--
    }
    fetchVideos()
  } catch (e) {
    // 错误消息已在 request.js 拦截器中显示
  }
}

// ===== 可见性开关（ch29：仅作者本人主页显示） =====

async function handleFlipVisibility(video) {
  const toPublic = video.visibility === 'PRIVATE'
  const actionText = toPublic ? '转公开' : '设私密'
  try {
    await ElMessageBox.confirm(
      toPublic
        ? `确定要将「${video.title}」转为公开吗？转公开后所有人都能看到它。`
        : `确定要将「${video.title}」设为私密吗？设为私密后仅自己可见，且会自动移出所在合集。`,
      actionText,
      { type: 'warning', confirmButtonText: `确认${actionText}`, cancelButtonText: '取消' }
    )
  } catch {
    return // 用户取消
  }
  try {
    await flipVisibility(video.id, toPublic ? 'PUBLIC' : 'PRIVATE')
    ElMessage.success(toPublic ? '视频已转公开' : '视频已设为私密')
    fetchVideos()
    if (activeTab.value === 'private') fetchPrivateVideos()
  } catch (e) {
    // 错误消息已在 request.js 拦截器中显示
  }
}

// ===== 关注 =====
async function fetchFollowStatus() {
  try {
    const res = await social.getFollowStatus(Number(route.params.id))
    if (res.code === 200) {
      following.value = res.data.following
      fansCount.value = res.data.fansCount || 0
      followeeCount.value = res.data.followeeCount || 0
    }
  } catch (e) { /* 未登录则 following=false */ }
}

async function handleFollow() {
  if (!userStore.isLoggedIn) {
    ElMessage.warning('请先登录')
    router.push('/login')
    return
  }
  try {
    const res = await social.toggleFollow(Number(route.params.id))
    if (res.code === 200) {
      following.value = res.data
      ElMessage.success(following.value ? '关注成功' : '已取消关注')
      fetchFollowStatus()
    }
  } catch (e) {
    ElMessage.error('操作失败')
  }
}

// ===== 收藏 Tab =====
async function fetchCollectGroups() {
  try {
    const res = await social.getGroupsByUser(Number(route.params.id))
    if (res.code === 200) {
      collectGroups.value = res.data || []
    }
  } catch (e) {
    collectGroups.value = []
  }
}

async function toggleGroup(groupId) {
  if (activeGroup.value && activeGroup.value.id === groupId) {
    activeGroup.value = null
    groupVideos.value = []
    return
  }
  const group = collectGroups.value.find(g => g.id === groupId)
  if (!group) return
  try {
    const res = await social.getGroupVideos(groupId)
    if (res.code === 200) {
      groupVideos.value = res.data || []
      activeGroup.value = group
    }
  } catch (e) {
    groupVideos.value = []
  }
}

// ===== 合集 Tab =====
async function fetchCollections() {
  try {
    const res = await collectionApi.getCollectionsByUser(Number(route.params.id))
    if (res.code === 200) {
      collections.value = res.data || []
    }
  } catch (e) {
    collections.value = []
  }
}

function goCollection(collectionId) {
  router.push(`/collection/${collectionId}`)
}

// ===== 合集编辑 / 删除（仅拥有者） =====
const editCollectionVisible = ref(false)
const editingCollection = ref(null)
const collectionForm = reactive({ name: '', description: '' })
const collectionSaving = ref(false)

function openEditDialog(c) {
  editingCollection.value = c
  collectionForm.name = c.name || ''
  collectionForm.description = c.description || ''
  editCollectionVisible.value = true
}

async function saveCollection() {
  if (!editingCollection.value) return
  const name = collectionForm.name.trim()
  if (!name) {
    ElMessage.warning('合集名称不能为空')
    return
  }
  collectionSaving.value = true
  try {
    const res = await collectionApi.updateCollection(editingCollection.value.id, {
      name,
      description: collectionForm.description,
    })
    if (res.code === 200) {
      const target = collections.value.find((c) => c.id === editingCollection.value.id)
      if (target) {
        target.name = name
        target.description = collectionForm.description.trim() || null
      }
      ElMessage.success('合集已更新')
      editCollectionVisible.value = false
    }
  } catch (e) {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    collectionSaving.value = false
  }
}

async function confirmDeleteCollection(c) {
  try {
    await ElMessageBox.confirm(
      `删除合集「${c.name}」？合集里的视频会保留，只是不再归入这个合集。`,
      '删除合集',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const res = await collectionApi.deleteCollection(c.id)
    if (res.code === 200) {
      collections.value = collections.value.filter((x) => x.id !== c.id)
      ElMessage.success('合集已删除')
    }
  } catch (e) {
    // 失败提示由 request 拦截器统一弹出
  }
}

// ===== 关注/粉丝列表 =====
async function fetchFollowingList() {
  try {
    const res = await social.getFollowing(Number(route.params.id))
    followingList.value = res.data || []
  } catch (e) {
    followingList.value = []
  }
}

async function fetchFollowersList() {
  try {
    const res = await social.getFollowers(Number(route.params.id))
    followersList.value = res.data || []
  } catch (e) {
    followersList.value = []
  }
}

function goUser(userId) {
  router.push(`/user/${userId}`)
}

function startEdit() {
  editForm.avatar = user.value.avatar || ''
  editForm.bio = user.value.bio || ''
  avatarTab.value = 'upload'
  editing.value = true
}

function goMessages() {
  router.push(`/messages?to=${route.params.id}`)
}

function formatJoinDate(createdAt) {
  if (!createdAt) return ''
  const date = new Date(createdAt)
  return `${date.getFullYear()}-${(date.getMonth() + 1).toString().padStart(2, '0')}`
}

function beforeAvatarUpload(file) {
  const isImage = file.type.startsWith('image/')
  if (!isImage) {
    ElMessage.error('只能上传图片文件')
    return false
  }
  const isLt5M = file.size / 1024 / 1024 < 5
  if (!isLt5M) {
    ElMessage.error('图片大小不能超过5MB')
    return false
  }
  return true
}

async function handleAvatarUpload(options) {
  const formData = new FormData()
  formData.append('file', options.file)
  try {
    const res = await request.post('/users/avatar', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    editForm.avatar = res.data
    ElMessage.success('头像上传成功')
  } catch (err) {
    ElMessage.error('头像上传失败')
  }
}

async function saveProfile() {
  try {
    await request.put('/users/profile', {
      avatar: editForm.avatar || undefined,
      bio: editForm.bio || undefined
    })
    ElMessage.success('资料更新成功')
    editing.value = false
    await fetchUser()
    // 改的是自己 -> 同步到全局 store，头部/侧边栏头像立即刷新
    const selfId = userStore.userId
    if (selfId && String(selfId) === String(route.params.id)) {
      userStore.updateAvatar(editForm.avatar)
    }
  } catch (err) {
    ElMessage.error(err.message || '更新失败')
  }
}

onMounted(() => {
  fetchUser()
  fetchVideos()
  fetchFollowStatus()
})

watch(() => route.params.id, () => {
  pageNum.value = 1
  activeTab.value = 'videos'
  activeGroup.value = null
  groupVideos.value = []
  privateVideos.value = []
  privateTotal.value = 0
  privatePageNum.value = 1
  collections.value = []
  followingList.value = []
  followersList.value = []
  following.value = false
  fansCount.value = 0
  followeeCount.value = 0
  fetchUser()
  fetchVideos()
  fetchFollowStatus()
})

// Tab 切换时懒加载对应列表
watch(activeTab, (tab) => {
  if (tab === 'favorites') fetchCollectGroups()
  if (tab === 'collections') fetchCollections()
  if (tab === 'private') fetchPrivateVideos()
  if (tab === 'following') fetchFollowingList()
  if (tab === 'followers') fetchFollowersList()
})
</script>

<style scoped>
.user-space {
  padding: 0 24px 40px;
}

/* 头部区域 */
.space-header {
  position: relative;
  margin-bottom: 24px;
}
.header-bg {
  position: absolute;
  top: 0; left: 0; right: 0;
  height: 180px;
  background: linear-gradient(135deg, var(--yt-red) 0%, var(--yt-red-hover) 100%);
  border-radius: 0 0 12px 12px;
}
.header-content {
  position: relative;
  display: flex;
  align-items: flex-end;
  gap: 24px;
  padding: 0 20px;
  padding-top: 60px;
}
.avatar-wrap {
  flex-shrink: 0;
  border: 4px solid var(--yt-bg-surface);
  border-radius: 50%;
  overflow: hidden;
  box-shadow: 0 2px 8px rgba(0,0,0,0.15);
  z-index: 1;
}
.space-avatar {
  width: 120px !important;
  height: 120px !important;
  font-size: 40px;
}
.header-info {
  flex: 1;
  padding-bottom: 8px;
}
.name-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.username {
  font-size: 22px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0;
}
.action-buttons {
  display: flex;
  gap: 8px;
}
.bio {
  font-size: 14px;
  color: var(--yt-text-secondary);
  margin: 0 0 12px 0;
  line-height: 1.5;
}
.stats {
  display: flex;
  gap: 24px;
}
.stat-item {
  font-size: 14px;
  color: var(--yt-text-secondary);
}
.stat-item strong {
  font-size: 16px;
  color: var(--yt-text-primary);
  font-weight: 500;
}

/* Tab 栏 */
.tab-bar {
  display: flex;
  gap: 32px;
  border-bottom: 1px solid var(--yt-border);
  margin-bottom: 24px;
}
.tab-item {
  padding: 10px 0;
  font-size: 15px;
  color: var(--yt-text-secondary);
  cursor: pointer;
  border-bottom: 2px solid transparent;
  transition: color 0.2s;
}
.tab-item:hover {
  color: var(--yt-text-primary);
}
.tab-item.active {
  color: var(--yt-text-primary);
  font-weight: 500;
  border-bottom-color: var(--yt-text-primary);
}

/* 视频网格 - YouTube 风格 */
.video-section {
  min-height: 300px;
}
.video-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--yt-grid-min), 1fr));
  gap: var(--yt-grid-gap);
}
.video-card-wrap {
  position: relative;
  border-radius: 12px;
  overflow: visible;
}
.video-actions {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 1;
}
.private-count {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

/* 收藏夹卡片 */
.collect-group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 12px;
  margin-bottom: 24px;
}
.collect-group-card {
  padding: 16px;
  background: var(--yt-bg-surface);
  border-radius: 12px;
  border: 1px solid var(--yt-border);
  cursor: pointer;
  transition: all 0.2s;
}
.collect-group-card:hover {
  border-color: var(--yt-text-primary);
  background: var(--yt-bg-page);
}
.cg-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin-bottom: 4px;
}
.cg-desc {
  font-size: 12px;
  color: var(--yt-text-secondary);
  line-height: 1.5;
  margin-bottom: 6px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.cg-count {
  font-size: 12px;
  color: var(--yt-text-secondary);
}
/* 拥有者的编辑/删除按钮：默认淡出，hover/focus 时出现 */
.collect-group-card {
  position: relative;
}
.cg-actions {
  position: absolute;
  top: 8px;
  right: 8px;
  display: flex;
  gap: 4px;
  opacity: 0;
  transition: opacity 0.15s ease;
}
.collect-group-card:hover .cg-actions,
.collect-group-card:focus-within .cg-actions {
  opacity: 1;
}
@media (hover: none) {
  .cg-actions {
    opacity: 1;
  }
}
.cg-action {
  width: 26px;
  height: 26px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--yt-border);
  border-radius: 6px;
  background: var(--yt-bg-surface);
  color: var(--yt-text-secondary);
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
}
.cg-action:hover {
  background: var(--yt-bg-surface-hover);
  color: var(--yt-text-primary);
}
.cg-action-danger:hover {
  background: var(--yt-status-danger-bg);
  border-color: var(--yt-danger-border-soft);
  color: var(--yt-danger-text-strong);
}
.cg-action:focus-visible {
  outline: 2px solid var(--yt-link);
  outline-offset: 1px;
}
.group-videos {
  margin-top: 16px;
}
.group-title {
  font-size: 15px;
  font-weight: 500;
  color: var(--yt-text-primary);
  margin: 0 0 12px 0;
}

/* 关注/粉丝列表 */
.user-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.user-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  background: var(--yt-bg-surface);
  border-radius: 12px;
  border: 1px solid var(--yt-border);
  cursor: pointer;
  transition: all 0.2s;
}
.user-item:hover {
  border-color: var(--yt-text-primary);
  background: var(--yt-bg-page);
}
.user-item-info {
  flex: 1;
}
.user-item-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--yt-text-primary);
}
.user-item-counts {
  font-size: 12px;
  color: var(--yt-text-secondary);
  margin-top: 2px;
}

/* 空状态 */
.empty-state {
  text-align: center;
  padding: 60px 0;
  color: var(--yt-text-secondary);
}
.empty-icon {
  font-size: 48px;
  margin-bottom: 12px;
}
.empty-state a {
  color: var(--yt-text-primary);
  font-weight: 500;
  text-decoration: none;
}
.empty-state a:hover {
  text-decoration: underline;
}

/* 分页 */
.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 24px;
}

/* 加载 */
.loading {
  max-width: 600px;
  margin: 50px auto;
  padding: 0 20px;
}

/* 头像编辑 */
.avatar-edit-section {
  width: 100%;
}
.avatar-upload-area {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  border: 1px dashed var(--yt-border-dashed);
  border-radius: 12px;
  padding: 16px;
  transition: border-color 0.2s;
}
.avatar-upload-area:hover {
  border-color: var(--yt-text-primary);
}
.upload-hint {
  font-size: 12px;
  color: #999; /* theme-keep: decor */
}
.avatar-preview {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}
.preview-label {
  font-size: 13px;
  color: #999; /* theme-keep: decor */
}

@media (max-width: 768px) {
  .header-content {
    flex-direction: column;
    align-items: center;
    text-align: center;
  }
  .name-row {
    flex-direction: column;
    gap: 8px;
  }
  .video-grid {
    grid-template-columns: 1fr;
  }
}

.banned-banner {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 16px 32px 0;
  padding: 10px 16px;
  border-radius: 8px;
  background: var(--yt-status-warn-bg);
  border: 1px solid var(--yt-status-warn-border);
  color: var(--yt-status-warn-fg);
  font-size: 14px;
}

.banned-icon {
  font-size: 16px;
}

@media (max-width: 767px) {
  .banned-banner {
    margin: 12px 16px 0;
  }
}
</style>
