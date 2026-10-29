#!/bin/bash
set -e

echo "=== 初始化视频站服务器环境 ==="

# 1. 创建目录结构
echo "创建目录..."
mkdir -p /data/videos/thumbnails
mkdir -p /data/avatars
mkdir -p /opt/video-site
mkdir -p /usr/share/nginx/html

# 2. 设置权限
echo "设置权限..."
chmod 755 /data/videos
chmod 755 /data/videos/thumbnails
chmod 755 /data/avatars
chmod 755 /opt/video-site
chmod 755 /usr/share/nginx/html

# 3. 检查 MySQL
echo "检查 MySQL..."
if ! command -v mysql &> /dev/null; then
    echo "MySQL 未安装，请先安装 MySQL 8"
    exit 1
fi

# 4. 创建数据库（如果不存在）
echo "创建数据库..."
mysql -u root -p"${MYSQL_PASSWORD}" -e "CREATE DATABASE IF NOT EXISTS video_site CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

# 5. 执行 schema.sql（如果表不存在）
echo "执行 schema..."
mysql -u root -p"${MYSQL_PASSWORD}" video_site < backend/src/main/resources/schema.sql

# 6. 安装 Nginx（如果未安装）
echo "检查 Nginx..."
if ! command -v nginx &> /dev/null; then
    echo "Nginx 未安装，请根据系统手动安装："
    echo "  Debian/Ubuntu: apt-get update && apt-get install -y nginx"
    echo "  CentOS/RHEL:   yum install -y nginx"
fi

echo "=== 初始化完成 ==="
