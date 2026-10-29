#!/bin/bash
set -e

echo "=== 开始部署视频站 ==="

# 配置
SERVER="root@192.168.1.101"
FRONTEND_DIST="frontend/dist"
BACKEND_JAR="backend/target/video-site-1.0.0.jar"

# 1. 上传前端静态文件
echo "上传前端静态文件..."
ssh $SERVER "rm -rf /usr/share/nginx/html/*"
scp -r $FRONTEND_DIST/* $SERVER:/usr/share/nginx/html/

# 2. 上传后端 JAR
echo "上传后端 JAR..."
scp $BACKEND_JAR $SERVER:/opt/video-site/

# 3. 上传配置文件
echo "上传配置文件..."
scp deploy/nginx.conf $SERVER:/etc/nginx/conf.d/video-site.conf
scp deploy/video-site.service $SERVER:/etc/systemd/system/video-site.service

# 4. 重载 systemd 配置
echo "重载 systemd..."
ssh $SERVER "systemctl daemon-reload"

# 5. 停止旧进程并重启
echo "重启后端..."
ssh $SERVER "systemctl stop video-site || true"
ssh $SERVER "systemctl start video-site"

# 6. 验证后端启动
echo "验证后端..."
sleep 5
ssh $SERVER "systemctl is-active video-site"

# 7. 重载 Nginx
echo "重载 Nginx..."
ssh $SERVER "nginx -t && nginx -s reload"

# 8. 验证部署
echo "验证部署..."
curl -s "http://192.168.1.101/api/health"

echo "=== 部署完成 ==="
