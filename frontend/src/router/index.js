import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    name: 'Home',
    component: () => import('../views/Home.vue')
  },
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('../views/Register.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/user/:id',
    name: 'UserProfile',
    component: () => import('../views/UserProfile.vue'),
    meta: { requiresAuth: true }
  },
  {
    path: '/upload',
    name: 'Upload',
    component: () => import('../views/Upload.vue'),
    meta: { requiresAuth: true }
  },
  {
    path: '/video/:id',
    name: 'VideoPlayer',
    component: () => import('../views/VideoPlayer.vue')
  },
  {
    path: '/collection/:id',
    name: 'Collection',
    component: () => import('../views/Collection.vue')
  },
  {
    path: '/search',
    name: 'Search',
    component: () => import('../views/Search.vue')
  },
  {
    path: '/messages/:userId?',
    name: 'Messages',
    component: () => import('../views/Messages.vue'),
    meta: { requiresAuth: true }
  },
  {
    path: '/notifications',
    name: 'Notifications',
    component: () => import('../views/Notifications.vue'),
    meta: { requiresAuth: true }
  },
  {
    path: '/settings',
    name: 'Settings',
    component: () => import('../views/Settings.vue'),
    meta: { requiresAuth: false }
  },
  // ===== 管理员后台路由 =====
  {
    path: '/admin/login',
    name: 'AdminLogin',
    component: () => import('../views/admin/AdminLogin.vue'),
    meta: { requiresAuth: false }
  },
  {
    path: '/admin',
    component: () => import('../components/AdminLayout.vue'),
    meta: { requiresAuth: true },
    children: [
      { path: '', redirect: '/admin/dashboard' },
      {
        path: 'dashboard',
        name: 'AdminDashboard',
        component: () => import('../views/admin/AdminDashboard.vue')
      },
      {
        path: 'users',
        name: 'AdminUsers',
        component: () => import('../views/admin/AdminUsers.vue')
      },
      {
        path: 'videos',
        name: 'AdminVideos',
        component: () => import('../views/admin/AdminVideos.vue')
      },
      {
        path: 'comments',
        name: 'AdminComments',
        component: () => import('../views/admin/AdminComments.vue')
      },
      {
        path: 'audit-rules',
        name: 'AdminAuditRules',
        component: () => import('../views/admin/AdminAuditRules.vue')
      },
      {
        path: 'ai-settings',
        name: 'AdminAiSettings',
        component: () => import('../views/admin/AiSettings.vue')
      }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 导航守卫：管理员路由使用 admin_token，普通路由使用 token
router.beforeEach((to, from, next) => {
  // 管理员路由
  if (to.path.startsWith('/admin')) {
    if (to.name === 'AdminLogin') {
      const adminToken = localStorage.getItem('admin_token')
      if (adminToken) {
        next('/admin/dashboard')
      } else {
        next()
      }
    } else {
      const adminToken = localStorage.getItem('admin_token')
      if (adminToken) {
        next()
      } else {
        next('/admin/login')
      }
    }
    return
  }

  // 普通用户路由
  const token = localStorage.getItem('token')
  if (to.meta.requiresAuth === false) {
    // 公开页面，但已登录用户访问登录/注册页时跳回首页
    if ((to.name === 'Login' || to.name === 'Register') && token) {
      next('/')
    } else {
      next()
    }
  } else {
    // 需认证页面
    if (token) {
      next()
    } else {
      next('/login')
    }
  }
})

export default router
