<template>
  <div class="upload-page">
    <div class="header">
      <h1>上传视频</h1>
      <el-button size="small" @click="router.push('/')">返回首页</el-button>
    </div>
    <el-card class="upload-card">
      <el-form label-width="80px" ref="formRef" :model="form">
        <el-form-item label="选择文件">
          <el-upload
            ref="uploadRef"
            :auto-upload="false"
            :limit="1"
            :on-change="handleFileChange"
            :file-list="fileList"
            accept=".mp4,.avi,.mov,.mkv,.webm"
          >
            <el-button type="primary" :icon="Upload">选择视频文件</el-button>
            <template #tip>
              <div class="el-upload__tip">支持 MP4, AVI, MOV, MKV, WebM，最大 500MB</div>
            </template>
          </el-upload>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="form.title" placeholder="请输入视频标题" maxlength="200" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="4" placeholder="请输入视频描述（可选）" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleUpload" :loading="uploading">上传</el-button>
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Upload as UploadIcon } from '@element-plus/icons-vue'
import request from '../api/request'

const router = useRouter()
const formRef = ref()
const uploadRef = ref()
const fileList = ref([])
const uploading = ref(false)

const form = reactive({
  title: '',
  description: '',
  file: null
})

function handleFileChange(file) {
  form.file = file.raw
}

async function handleUpload() {
  if (!form.file) {
    ElMessage.warning('请先选择视频文件')
    return
  }
  if (!form.title) {
    ElMessage.warning('请输入视频标题')
    return
  }

  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', form.file)
    formData.append('title', form.title)
    if (form.description) {
      formData.append('description', form.description)
    }
    const res = await request.post('/videos/upload', formData)
    ElMessage.success('上传成功')
    router.push('/')
  } catch (err) {
    // Error message already handled by request interceptor
  } finally {
    uploading.value = false
  }
}
</script>

<style scoped>
.upload-page {
  max-width: 600px;
  margin: 0 auto;
  padding: 20px;
}
.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}
.upload-card {
  padding: 10px;
}
.el-upload__tip {
  color: #999;
  font-size: 13px;
  margin-top: 5px;
}
</style>
