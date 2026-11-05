#!/usr/bin/env bash
#
# new-chapter-worktree.sh
# 从干净的 master 基线为每章创建独立 worktree。
#
# 用法:
#   ./scripts/new-chapter-worktree.sh <章节号> <主题>
#   例: ./scripts/new-chapter-worktree.sh 3 search
#
# 行为:
#   - 基于 master（干净基线）创建新分支 chapter-<章节号>-<主题>
#   - 在主仓库同级的 worktrees/ 目录创建 worktree
#   - 改砸了可整目录删除，master 不受影响
#
set -euo pipefail

if [ "$#" -ne 2 ]; then
  echo "用法: $0 <章节号> <主题>" >&2
  echo "例:   $0 3 search" >&2
  exit 1
fi

CHAPTER="$1"
TOPIC="$2"

# 主题用于分支名，不能含空格/特殊字符
if [[ "$TOPIC" =~ [[:space:]] ]]; then
  echo "❌ 主题不能含空格（会用于分支名），请用连字符，如 search-api" >&2
  exit 1
fi

# 定位主仓库根（worktree list 首条即主仓库，兼容在 worktree 内运行）
MAIN_REPO="$(git worktree list --porcelain | sed -n 's/^worktree //p' | head -1)"
if [ -z "$MAIN_REPO" ]; then
  echo "❌ 未找到主仓库，请在项目仓库内运行" >&2
  exit 1
fi

WORKTREE_BASE="$(dirname "$MAIN_REPO")/worktrees"
BRANCH="chapter-${CHAPTER}-${TOPIC}"
WORKTREE_PATH="${WORKTREE_BASE}/${BRANCH}"

# 主仓库工作区必须干净（无未提交 + 无已暂存改动）
if ! git -C "$MAIN_REPO" diff --quiet || ! git -C "$MAIN_REPO" diff --cached --quiet; then
  echo "❌ 主仓库工作区不干净，请先提交或暂存改动再创建 worktree：" >&2
  git -C "$MAIN_REPO" status --short >&2
  exit 1
fi

# 分支 / 目录不能已存在
if git -C "$MAIN_REPO" rev-parse --verify "refs/heads/${BRANCH}" >/dev/null 2>&1; then
  echo "❌ 分支 ${BRANCH} 已存在" >&2
  exit 1
fi
if [ -e "$WORKTREE_PATH" ]; then
  echo "❌ 目录 ${WORKTREE_PATH} 已存在" >&2
  exit 1
fi

mkdir -p "$WORKTREE_BASE"
git -C "$MAIN_REPO" worktree add -b "$BRANCH" "$WORKTREE_PATH" master

echo ""
echo "✅ worktree 已创建"
echo "   路径: ${WORKTREE_PATH}"
echo "   分支: ${BRANCH}（基于 master 基线）"
echo ""
echo "   进入开发: cd \"${WORKTREE_PATH}\""
echo ""
echo "   该章完成合并回 master（推荐 squash merge）："
echo "     cd \"${MAIN_REPO}\" && git checkout master"
echo "     git merge --squash ${BRANCH}"
echo "     git commit -m \"feat: 章节内容（合并自 ${BRANCH}）\""
echo "     git worktree remove \"${WORKTREE_PATH}\""
echo "     git branch -d ${BRANCH}"
echo ""
echo "   改砸了想重来（二选一）："
echo "     1) git -C \"${MAIN_REPO}\" worktree remove \"${WORKTREE_PATH}\""
echo "     2) rm -rf \"${WORKTREE_PATH}\" && git -C \"${MAIN_REPO}\" worktree prune"
echo "   若分支也需清理：git -C \"${MAIN_REPO}\" branch -D ${BRANCH}"
