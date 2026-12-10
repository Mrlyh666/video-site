#!/bin/bash
set -e

echo "=== Docker 部署视频站 ==="

SERVER="root@192.168.1.101"
DEPLOY_DIR="/opt/video-site"

# 1. 上传前端静态文件
echo "上传前端静态文件..."
ssh $SERVER "rm -rf /usr/share/nginx/html/*"
scp -r frontend/dist/* $SERVER:/usr/share/nginx/html/

# 2. 上传后端 JAR
echo "上传后端 JAR..."
scp backend/target/video-site-1.0.0.jar $SERVER:$DEPLOY_DIR/

# 3. 上传 Docker 部署文件
echo "上传部署文件..."
scp deploy/Dockerfile.backend $SERVER:$DEPLOY_DIR/
scp deploy/nginx-docker.conf $SERVER:$DEPLOY_DIR/
# compose 文件只在服务器上不存在时才上传：线上通常有本机的数据盘路径/.env，
# 每次覆盖会把线上配置冲掉（曾经用旧物理盘路径覆盖过 /srv/wd/data）。
if ssh $SERVER "test -f $DEPLOY_DIR/docker-compose.yml"; then
  echo "服务器已有 docker-compose.yml，保留不动（如确需更新请手工合并）"
else
  scp deploy/docker-compose.yml $SERVER:$DEPLOY_DIR/
fi

# 4. 数据库结构由应用启动时的 VideoSchemaMigration 幂等迁移，这里不再执行 schema.sql。
#    只有"全新库首次部署"才需要手工导入一次 schema.sql：
#    docker exec -i <mysql容器> mysql -uroot -p"$MYSQL_PASSWORD" video_site < schema.sql
echo "数据库结构：应用启动时自动迁移（首次空库请手工导入一次 schema.sql）"

# 5. 构建并启动 Docker 容器
echo "构建后端镜像..."
ssh $SERVER "cd $DEPLOY_DIR && docker compose build"

echo "启动服务..."
ssh $SERVER "cd $DEPLOY_DIR && docker compose up -d"

# 6. 验证
echo "验证部署..."
sleep 5
ssh $SERVER "cd $DEPLOY_DIR && docker compose ps"
ssh $SERVER "curl -fsS http://127.0.0.1:8080/api/health && echo"

echo "=== 部署完成 ==="
echo "访问: http://192.168.1.101:8080"
