import axios from 'axios'
import { ElMessage } from 'element-plus'

const request = axios.create({
  baseURL: '/api',
  timeout: 30000
})

// 请求拦截器
request.interceptors.request.use(
  (config) => {
    // 管理员 API 使用 admin_token，普通 API 使用 token
    if (config.url && config.url.startsWith('/admin/')) {
      const adminToken = localStorage.getItem('admin_token')
      if (adminToken) {
        config.headers.Authorization = `Bearer ${adminToken}`
      }
    } else {
      const token = localStorage.getItem('token')
      if (token) {
        config.headers.Authorization = `Bearer ${token}`
      }
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

// 响应拦截器
request.interceptors.response.use(
  (response) => {
    const res = response.data
    if (res.code !== 200) {
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message || '请求失败'))
    }
    return res
  },
  (error) => {
    if (error.response && error.response.status === 401) {
      const isAdminRequest = error.config?.url?.startsWith('/admin/')
      if (isAdminRequest) {
        ElMessage.error('管理员登录已过期')
        localStorage.removeItem('admin_token')
        localStorage.removeItem('adminId')
        localStorage.removeItem('admin_username')
        window.location.href = '/admin/login'
      } else {
        ElMessage.error('未登录或登录已过期')
        localStorage.removeItem('token')
        localStorage.removeItem('userId')
        localStorage.removeItem('username')
        window.location.href = '/login'
      }
    } else if (!error.config?.silent) {
      ElMessage.error(error.message || '网络错误')
    }
    return Promise.reject(error)
  }
)

export default request
