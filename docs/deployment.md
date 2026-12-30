# 部署手册（192.168.1.101）

> 线上形态：Docker Compose（`nginx` + `backend`），MySQL 在宿主机容器里，视频/缩略图/头像数据在 `/srv/wd/data`。
> 当前线上版本：master `907ed97`（ch30 搜索页改造 + ch31 iOS 视口适配 + ch32 液态玻璃视觉/键盘适配 + ch33 上传失败自愈）。最近一次备份：`/srv/wd/backups/ch_20261230_162604`（ch33 部署，含 jar/.env/html 整套）；上一版备份 `video-site-20261221_190546`（ch29）保留。
>
> 注意（2026-12-30 发现）：库里 `app_config` 的 `ai.chat.base-url` 是 `https://discovery-api.intern-ai.org.cn/v1`（管理页改的，DB 优先于 .env），与 .env 里的阿里云地址不同。该端点在线（无 key 返回 401），语义检索实测正常（"集合"→精准命中集合进阶系列）。排查 AI 问题时先查库里的值，别只看 .env。

## 0. 目录与挂载

```
/opt/video-site/
  video-site-1.0.0.jar      # 后端包，被 Dockerfile.backend COPY 进镜像
  Dockerfile.backend
  docker-compose.yml
  .env                      # MYSQL_PASSWORD / JWT_SECRET / AI_*
  nginx-docker.conf

/usr/share/nginx/html/      # 前端 dist（宿主目录，nginx 只读挂载）
/srv/wd/data/               # 视频、缩略图、头像（backend 与 nginx 都挂 /data）
/srv/wd/backups/            # 每次部署前的备份
```

compose 关键点：

- `backend.environment` 里显式注入 MYSQL_HOST/PASSWORD、JWT_SECRET + **AI_CONFIG_ENC_KEY（ch28 新增，AI 设置加密密钥，见下表）**；其余 `AI_*` 靠 `env_file: - .env` 注入（ch25 部署时在服务器 compose 上补的），否则 `ai-search`/`ai-suggest` 会静默降级。
- `backend.extra_hosts: host.docker.internal:host-gateway` + `MYSQL_HOST=host.docker.internal`：容器连宿主机上的 MySQL。
- `nginx` 挂 `./nginx-docker.conf`（含 `/api` 反代与 `/ws` WebSocket 升级）和 `/usr/share/nginx/html:ro`。

### 环境变量（.env / 容器 env）

| 变量 | 作用 | 备注 |
|---|---|---|
| `MYSQL_HOST` / `MYSQL_PASSWORD` | 数据库地址/密码 | compose 显式注入；容器内 `host.docker.internal` 连宿主 MySQL |
| `JWT_SECRET` | JWT 签名密钥 | ≥32 字符 |
| `VIDEO_UPLOADPATH` / `AVATAR_UPLOADPATH` | 上传/头像落盘路径 | 容器内指向 `/data` 挂载 |
| `AI_CHAT_*` / `AI_EMBED_*` / `AI_RERANK_*` | AI 三路能力的 env 默认值（enabled/baseUrl/apiKey/model/…） | ch25 引入；**ch28 起仅作首次启动补种的默认值**，之后以库里 `app_config` 为准（DB 优先于 env） |
| `AI_CONFIG_ENC_KEY` | AI 设置加密密钥（ch28） | 管理页保存的 api-key 用 AES-GCM 加密入库，此变量是解密口令（PBKDF2 派生）。**Docker 部署必须设置**：compose WORKDIR 是 /app，相对路径的密钥文件随容器层丢失，不设则库中密文全部不可解密 |
| `ai.connect-timeout-seconds` / `ai.read-timeout-seconds` / `ai.suggest.tags` / `ai.suggest.cache-minutes` | AI 全局参数默认值 | yml 键；同样仅作补种默认，管理页「全局参数」分组可在线改 |

> **ch28 起「改 AI 配置不再需要登服务器」**：管理页「AI 设置」保存即生效（客户端按版本号惰性重建，无需重启），换模型/换 key/调超时/改建议标签都在页面上点。唯一必须留在 `.env` 的是 `AI_CONFIG_ENC_KEY`——它是解密库中密文的口令，丢了密文就全部作废。
>
> 本地开发不设 `AI_CONFIG_ENC_KEY` 时，首次启动会在 `backend/data/ai-config.key` 自动生成密钥文件（`.gitignore` 已忽略 `backend/data/`；POSIX 环境建议 `chmod 600` 仅属主可读）。该文件只适合本地，容器里必须用环境变量（见 pitfalls 2.6）。

## 1. 本机构建

```powershell
cd backend
$env:MYSQL_PASSWORD='1234'
mvn -q -gs settings.xml -DskipTests package        # → target/video-site-1.0.0.jar

cd ..\frontend
npm run build                                      # → dist/
# 打包成单个 tar 便于上传
tar -czf ..\tools\__dist.tar.gz -C dist .
```

## 2. 上传（SFTP）

服务器只开了密码登录的 SSH（root/lyh1234）。用 paramiko 写个一次性脚本 SFTP 上传（密码放环境变量 `SSH_PASS`，不要写进仓库文件）：

```powershell
python tools\__upload.py `
  backend\target\video-site-1.0.0.jar /tmp/video-site-1.0.0.jar.new `
  tools\__dist.tar.gz              /tmp/dist.tar.gz `
  .env.local                        /tmp/ai.env
```

## 3. 备份 → 替换 → 重启（服务器上执行）

```bash
cd /opt/video-site
TS=$(date +%Y%m%d_%H%M%S); BK=/srv/wd/backups/ch_$TS
mkdir -p "$BK/html"
cp video-site-1.0.0.jar "$BK/video-site-1.0.0.jar.old"
cp docker-compose.yml .env "$BK/"
cp -a /usr/share/nginx/html/. "$BK/html/"

mv /tmp/video-site-1.0.0.jar.new video-site-1.0.0.jar
rm -rf /usr/share/nginx/html/* && tar -xzf /tmp/dist.tar.gz -C /usr/share/nginx/html

# AI_* 覆盖进 .env（先删旧 AI_ 行再追加，避免重复键）
grep -v '^AI_' .env > .env.new && grep '^AI_' /tmp/ai.env >> .env.new && mv .env.new .env && chmod 600 .env
rm -f /tmp/ai.env /tmp/dist.tar.gz

docker compose build backend
docker compose up -d backend nginx
```

`docker compose up` 后后端约 **40–45 秒**才就绪（arm64 + Spring Boot 冷启动），**这之前 `/api/health` 返回 502 属正常**。

## 4. 验收清单（必做）

```bash
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/api/health          # 200
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/                    # 200
curl -s 'http://127.0.0.1:8080/api/videos/search?keyword=java&pageNum=1&pageSize=2' # code 200
curl -s --get --data-urlencode 'keyword=怎么遍历集合' --data 'pageNum=1&pageSize=3' \
     'http://127.0.0.1:8080/api/videos/ai-search'                                  # code 200 + 命中中文标题
```

- 管理员：`POST /api/admin/ai/index` → `{"code":200,"data":<已向量化视频数>}`（已有向量时返回总数，不会重复烧钱）
- 用户：`POST /api/videos/ai-suggest` body `{"title":"..."}` → `available:true`
- 库：`SHOW TABLES LIKE 'video_embeddings'` 有表；`SELECT COUNT(*) FROM video_embeddings` 与已通过视频数一致
- 内存：`docker stats --no-stream` 里 backend 常驻 300~400MB；宿主机 `free -h` 至少留 1G 可用（否则 dsh 容器会被 OOM kill）

## 5. 回滚

```bash
cd /opt/video-site
cp /srv/wd/backups/<BK>/video-site-1.0.0.jar.old video-site-1.0.0.jar
cp /srv/wd/backups/<BK>/docker-compose.yml .env /opt/video-site/
rm -rf /usr/share/nginx/html/* && cp -a /srv/wd/backups/<BK>/html/. /usr/share/nginx/html/
docker compose up -d --build backend nginx
```

## 6. 踩坑

1. **`/api/health` 502**：要么还在启动（等 40s 再看），要么后端启动失败——`docker logs video-site-backend | tail -40` 看最后一个异常。
2. **`docker logs` 中文乱码**：是终端/流编码问题，不是库里的数据坏了；核对数据用 `mysql -e` 或接口返回。
3. **`.env` 没有 `AI_*`**：`ai-search` 会退化成只有关键词结果、`ai-suggest` 返回 `available:false`，不会报错，容易误判"功能没上"。
4. **AI 调用在容器里要能出外网**（SiliconFlow），且是远程 API，不吃服务器内存——别把模型跑在 192.168.1.101 上（3.8G 内存跑不动）。
5. **不要用 GET 调 `/api/admin/ai/index`**：它是 `POST`，GET 会返回 405（`GlobalExceptionHandler` 已转成 405，不再是 500）。
