import { defineStore } from 'pinia'
import request from '../api/request'

export const useUserStore = defineStore('user', {
  state: () => ({
    token: localStorage.getItem('token') || '',
    userId: localStorage.getItem('userId') ? Number(localStorage.getItem('userId')) : null,
    username: localStorage.getItem('username') || '',
    avatar: localStorage.getItem('avatar') || ''
  }),

  getters: {
    isLoggedIn: (state) => !!state.token
  },

  actions: {
    async login(credentials) {
      const res = await request.post('/auth/login', credentials)
      this.token = res.data.token
      this.userId = res.data.userId
      this.username = res.data.username
      this.avatar = res.data.avatar || ''
      localStorage.setItem('token', this.token)
      localStorage.setItem('userId', this.userId)
      localStorage.setItem('username', this.username)
      localStorage.setItem('avatar', this.avatar)
    },

    async register(data) {
      await request.post('/auth/register', data)
    },

    logout() {
      this.token = ''
      this.userId = null
      this.username = ''
      this.avatar = ''
      localStorage.removeItem('token')
      localStorage.removeItem('userId')
      localStorage.removeItem('username')
      localStorage.removeItem('avatar')
    }
  }
})
