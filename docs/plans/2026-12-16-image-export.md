# 图片导出 Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** 复现参考图的米色纸面、NGA 页眉和正文比例，保留评论、日期与二维码。

**Architecture:** 复用现有 HTML 渲染，在 forImage 分支插入页眉和图片数。使用 image-export 限定样式，避免复制模板或改变 PDF。

**Tech Stack:** Kotlin、Android WebView、CSS。

---

1. 检查 `app/src/main/assets/article_export_template.html` 的图片分支：旧版只有顶部留白，缺少页眉与纸面效果。
2. 修改 `app/src/main/java/com/ngalite/app/data/ExportManager.kt`：从已有 URL 提取数字 tid，统计主楼 Image 节点，缺失时省略；同步位图底色。
3. 在上述模板按 960px 参考宽度映射外边距 24、内边距 48、标题 46、正文 32/49，回复与页脚沿用纸面。
4. 运行 `./gradlew.bat :app:assembleDebug --offline`，检查 APK 模板、窄屏长标题和无回复状态。
