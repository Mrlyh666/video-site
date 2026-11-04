import { defineStore } from 'pinia'
import request from '../api/request'

export const useAdminStore = defineStore('admin', {
  state: () => ({
    token: localStorage.getItem('admin_token') || '',
    adminId: localStorage.getItem('adminId') ? Number(localStorage.getItem('adminId')) : null,
    username: localStorage.getItem('admin_username') || ''
  }),

  getters: {
    isLoggedIn: (state) => !!state.token
  },

  actions: {
    async login(credentials) {
      const res = await request.post('/admin/login', credentials)
      this.token = res.data.token
      this.adminId = res.data.adminId
      this.username = res.data.username
      localStorage.setItem('admin_token', this.token)
      localStorage.setItem('adminId', this.adminId)
      localStorage.setItem('admin_username', this.username)
    },

    logout() {
      this.token = ''
      this.adminId = null
      this.username = ''
      localStorage.removeItem('admin_token')
      localStorage.removeItem('adminId')
      localStorage.removeItem('admin_username')
    }
  }
})
