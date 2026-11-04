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
scp deploy/docker-compose.yml $SERVER:$DEPLOY_DIR/
scp deploy/nginx-docker.conf $SERVER:$DEPLOY_DIR/

# 4. 执行 schema.sql（确保新表存在）
echo "更新数据库 schema..."
scp backend/src/main/resources/schema.sql $SERVER:/tmp/schema.sql
# MySQL 密码通过环境变量传入
ssh $SERVER "mysql -u root -p\"${MYSQL_PASSWORD}\" video_site < /tmp/schema.sql && rm /tmp/schema.sql"

# 5. 构建并启动 Docker 容器
echo "构建后端镜像..."
ssh $SERVER "cd $DEPLOY_DIR && docker compose build"

echo "启动服务..."
ssh $SERVER "cd $DEPLOY_DIR && docker compose up -d"

# 6. 验证
echo "验证部署..."
sleep 5
ssh $SERVER "docker compose ps"

echo "=== 部署完成 ==="
echo "访问: http://192.168.1.101"
