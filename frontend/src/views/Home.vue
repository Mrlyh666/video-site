<template>
  <div class="home">
    <h1>视频网站首页</h1>
    <el-button type="primary" @click="checkHealth">测试后端连接</el-button>
    <p v-if="healthMsg" class="health-msg">{{ healthMsg }}</p>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import request from '../api/request'

const healthMsg = ref('')

async function checkHealth() {
  try {
    const res = await request.get('/health')
    healthMsg.value = `后端状态：${res.data}`
  } catch (e) {
    healthMsg.value = '后端连接失败'
  }
}
</script>

<style scoped>
.home {
  max-width: 800px;
  margin: 50px auto;
  text-align: center;
}
.health-msg {
  margin-top: 20px;
  color: #666;
}
</style>
