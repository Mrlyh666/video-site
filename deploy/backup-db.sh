#!/bin/bash
set -e

# 数据库备份脚本
# 建议通过 crontab 每日执行：0 2 * * * /opt/video-site/backup-db.sh

BACKUP_DIR="/data/backups"
DATE=$(date +%Y%m%d_%H%M%S)
BACKUP_FILE="$BACKUP_DIR/video_site_$DATE.sql.gz"

mkdir -p $BACKUP_DIR

echo "备份数据库到 $BACKUP_FILE..."
mysqldump -u root -p"${MYSQL_PASSWORD}" video_site | gzip > $BACKUP_FILE

echo "备份完成: $BACKUP_FILE"

# 保留最近 30 天的备份
echo "清理 30 天前的备份..."
find $BACKUP_DIR -name "video_site_*.sql.gz" -mtime +30 -delete

echo "备份清理完成"
