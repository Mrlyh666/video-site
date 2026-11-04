# 隐私信息替换指南

推送到远程仓库前，所有敏感信息已替换为占位符或环境变量引用。部署/运行前请按以下清单替换为自己的值。

## 替换清单

### 1. Docker 部署

| 文件 | 位置 | 当前值 | 替换为 |
|---|---|---|---|
| `deploy/docker-compose.yml` | backend environment | `${MYSQL_PASSWORD}` | 你的 MySQL 密码 |
| `deploy/docker-compose.yml` | backend environment | `${JWT_SECRET}` | 你的 JWT 密钥（至少32字符） |
| `deploy/docker-deploy.sh` | mysql 命令 | `${MYSQL_PASSWORD}` | 你的 MySQL 密码 |

**操作方式**：
```bash
cd deploy
cp .env.example .env
# 编辑 .env，填入实际值
vim .env
```

### 2. 后端开发环境

| 文件 | 位置 | 当前值 | 替换为 |
|---|---|---|---|
| `backend/src/main/resources/application.yml` | spring.datasource.url | `${MYSQL_HOST:192.168.1.101}` | 你的 MySQL 地址 |
| `backend/src/main/resources/application.yml` | spring.datasource.password | `${MYSQL_PASSWORD}` | 你的 MySQL 密码 |
| `backend/src/main/resources/application.yml` | jwt.secret | `${JWT_SECRET:dev_only_...}` | 你的 JWT 密钥 |

**操作方式**：
```bash
# 开发环境通过环境变量设置
export MYSQL_PASSWORD=your_password
export JWT_SECRET=your_jwt_secret
```

### 3. 服务器部署路径

| 文件 | 说明 |
|---|---|
| `deploy/docker-compose.yml` | 挂载路径 `/media/devmon/sdc1-ata-WDC_WD10EVVS-63M/data` 需根据实际磁盘路径修改 |
| `deploy/docker-compose.yml` | 端口 `8080:80` 如被占用需修改 |
| `deploy/nginx-docker.conf` | Nginx 路径需与服务器实际路径一致 |

### 4. 管理员账号

| 项目 | 说明 |
|---|---|
| 管理员登录 | `/admin/login` 页面 |
| 管理员账号 | 数据库 `admins` 表中的记录（默认 `admin`） |
| 管理员密码 | 数据库 `admins` 表中存储的 BCrypt 哈希 |

如需创建新管理员，可执行 SQL：
```sql
INSERT INTO admins (username, password) VALUES ('newadmin', '<BCrypt哈希>');
```

### 5. SSH 部署

| 文件 | 说明 |
|---|---|
| `deploy/docker-deploy.sh` | `SERVER="root@192.168.1.101"` 需改为你的服务器地址 |

---

## 快速检查命令

```bash
# 检查是否还有硬编码的密码
grep -r "1234" deploy/ backend/src/main/resources/
grep -r "myVideoSiteSecretKey" backend/src/

# 检查环境变量引用是否正确
grep -r "MYSQL_PASSWORD" deploy/ backend/src/main/resources/
grep -r "JWT_SECRET" deploy/ backend/src/main/resources/
```
