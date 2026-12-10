# 每章独立 worktree 工作流

> 本工作流自 ch23 起启用，**取代此前"全部在 master 上开发"的决定**（见 `.superpowers/sdd/2026-10-29-chapter-2-user-system/progress.md` 的 Ruling）。仅影响后续新章节，历史章节不变。

## 核心思想

- `master` 始终保持为**干净的基线**：工作区干净、可随时作为新章节的起点。
- 每开一章新功能，从 `master` 拉一个**独立 worktree + 新分支**。
- 改砸了：删掉那个 worktree 目录即可，`master` 一字不动。
- worktree 是 git 层面功能，**不改任何业务代码**；现有章节（ch01–ch22）原样留在 master，无需迁移。

## 约定

| 项 | 取值 |
|---|---|
| 基线分支 | `master` |
| worktree 目录 | 主仓库**同级**的 `worktrees/`（如 `.../claude code/worktrees/`） |
| 分支命名 | `chapter-<章节号>-<主题>`（主题用连字符，不含空格，如 `chapter-3-search`） |

## 操作

### 1. 开新章

```bash
./scripts/new-chapter-worktree.sh <章节号> <主题>
# 例: ./scripts/new-chapter-worktree.sh 3 search
```

脚本会校验主仓库工作区干净，并在 `worktrees/chapter-<章节号>-<主题>` 创建基于 `master` 的 worktree。

### 2. 进入开发

```bash
cd worktrees/chapter-3-search
# 正常开发、提交（提交只影响本分支，不影响 master）
```

### 3. 该章完成，合并回 master

**推荐：squash merge**（保留 master 历史整洁，每章一个 commit）

```bash
cd <主仓库路径>
git checkout master
git merge --squash chapter-3-search
git commit -m "feat: ch3 搜索功能（合并自 chapter-3-search）"
git worktree remove worktrees/chapter-3-search
git branch -d chapter-3-search
git push atomgit master
```

**备选：普通 merge**（保留完整开发历史）

```bash
cd <主仓库路径>
git checkout master
git merge chapter-3-search
git worktree remove worktrees/chapter-3-search
git branch -d chapter-3-search
git push atomgit master
```

### 4. 改砸了想重来

```bash
# 方式一：用 git 清理
git -C <主仓库路径> worktree remove <worktree路径>
# 方式二：直接删目录，再 prune 注册表
rm -rf <worktree路径>
git -C <主仓库路径> worktree prune
```

无论哪种方式，`master` 都不受影响。

## 备注

- 脚本需在 **Git Bash** 中运行（Windows 自带 Git 即可，`git worktree` 是 git 自带子命令，无需额外安装）。
- 若主仓库有未提交改动，脚本会拒绝创建，避免把脏状态带进新章节基线。
- **上传目录要显式指向主仓库**：`backend/uploads/` 被 git 忽略，新建的 worktree 里是空目录；在那里面启动的后端会找不到头像、封面、视频（全部 404）。启动时用环境变量指回主仓库：

  ```powershell
  cd <worktree>\backend
  $env:MYSQL_PASSWORD='1234'
  $env:VIDEO_UPLOADPATH='<主仓库>\backend\uploads\videos\'
  $env:VIDEO_CHUNKPATH='<主仓库>\backend\uploads\chunks\'
  $env:AVATAR_UPLOADPATH='<主仓库>\backend\uploads\avatars\'
  mvn spring-boot:run -gs settings.xml
  ```
