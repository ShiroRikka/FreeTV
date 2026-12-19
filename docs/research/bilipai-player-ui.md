# BiliPai 播放页控制层参照调研

> 票据：[ShiroRikka/Takanashi#78](https://github.com/ShiroRikka/Takanashi/issues/78)（地图 #77 的调研子票）
> 参照对象：`jay3-yy/BiliPai`（Kotlin + Compose，GPL-3.0），`main` 基线 **`e99326dd15bbffca47899d513a8682747a76859e`**（2026-12-18，5,799 star）
> 本文只记录事实、数值与状态规则，**不拷贝 GPL 源码**。文内出现的最小片段仅用于引用定位，版权归 BiliPai 作者所有（GPL-3.0）；Takanashi 的实现须按本文规格重新编写。
> 行号均对应该基线 commit；只读核对（`gh api` + 临时浅克隆 grep），**未实际构建或运行**。

---

## 0. 基线与方法

| 项 | 值 | 来源 |
| --- | --- | --- |
| 仓库 / 默认分支 | `jay3-yy/BiliPai` / `main` | `gh api repos/jay3-yy/BiliPai` |
| 基线 commit | `e99326dd15bbffca47899d513a8682747a76859e` | `gh api repos/jay3-yy/BiliPai/commits/main` |
| commit 时间 | 2026-12-18T17:22:10Z（仓库 pushed_at 17:37:12Z） | 同上 |
| License | GPL-3.0 | `gh api repos/jay3-yy/BiliPai` |
| Star | 5,799 | 同上 |
| 文件树 | 8,037 项（`git/trees/<sha>?recursive=1`，未 truncated） | GitHub Git Trees API |

方法：

1. 用 `gh api` 拉取仓库元信息与完整文件树，确认活文件与死文件。
2. 将基线 commit 浅克隆到临时目录，用 `grep -n` / `nl` / `awk NR` 逐条核对先验调研给出的路径、行号与数值。
3. 只写核对得到的内容；先验与实际不符或有歧义处集中记在[附录 A](#附录-a与上一轮先验的差异纠偏)。

证据链接前缀（下文简写 `…/<path>:<line>`）：

`https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/`

---

## 1. 控制层总装与模式判定

### 1.1 活路径与配套文件

| 文件（`app/src/main/java/com/android/purebilibili/…`，另注除外） | 行数 | 角色 | Takanashi 是否参照 |
| --- | ---: | --- | --- |
| `feature/video/ui/overlay/VideoPlayerOverlay.kt` | 5,060 | **活控制层总装**：状态、scrim、顶/底栏、锁定、浮层挂载 | 是（规则/数值） |
| `…/ui/overlay/FullscreenPlayerOverlay.kt` | 2,069 | 小窗展开全屏的旧叠加层；生产仅 `MainActivity.kt:1875`（MiniPlayer 展开）引用 | 否 |
| `…/ui/overlay/BottomRightControls.kt` | 139 | 旧横屏 chip 行；**全仓无生产调用点**（仅自身/策略） | 否 |
| `…/ui/overlay/BottomControlBar.kt` | 700 | 底栏两套布局：常规（内嵌/横屏）与竖屏全屏专属 | 是 |
| `…/ui/overlay/TopControlBar.kt` | 1,037 | 顶栏：返回/标题/作者/互动行/快捷入口/时间电量 | 是 |
| `…/ui/overlay/PortraitPlayerChrome.kt` | 333 | 竖屏全屏的信息区（标题作者）与 `PortraitPlaybackControls` 按钮行 | 部分 |
| `…/ui/overlay/PlayerControlRows.kt` | 309 | 底栏常量、左右分组 `PiliPlayerBar`、图标/文字/播放键控件 | 是 |
| `…/ui/overlay/PlayerControlGlass.kt` | 226 | 液态玻璃外壳与动效时长 token（`34dp` 圆键常量在此） | 仅取数值 |
| `…/ui/overlay/VideoPlayerOverlayVisualPolicy.kt` | 186 | scrim 高度分档、chrome 模式判定 | 是 |
| `…/ui/overlay/VideoOverlayChromeMotion.kt` | 13 | 遮罩/控件淡入淡出时长与曲线 | 是 |
| `…/ui/overlay/PlayerControlsAutoHide.kt` | 74 | 自动隐藏超时、焦点/读屏/无障碍放大 | 是 |
| `…/ui/overlay/CenterPlaybackControl.kt` | 107 | 中央播放键（56/72dp）与默认隐藏设置 | 是 |
| `…/ui/overlay/PersistentProgressBar.kt` | 80 | 控件隐藏时 2dp 常驻底条 | 是 |
| `…/ui/overlay/VideoProgressBar.kt` | 916 | 自绘进度条 + 拖拽预览 + 底部行 | 是（裁剪） |
| `…/ui/overlay/VideoProgressBarLayoutPolicy.kt` | 114 | 进度条尺寸分档 | 是（裁剪） |
| `…/ui/overlay/PortraitProgressBar.kt` | 461 | 独立的竖屏进度条实现（2dp→5dp） | 仅取数值 |
| `…/ui/overlay/PortraitProgressBarLayoutPolicy.kt` | 101 | 竖屏进度条尺寸分档 | 仅取数值 |
| `…/ui/overlay/VideoPlayerOverlayProgressState.kt` | 111 | `PlayerProgress` 快照与观测循环 | 思路 |
| `…/ui/overlay/NativePlayerSideControls.kt` | 86 | 横屏侧键（非玻璃 34dp 圆角方 `0x45000000`） | 是 |
| `…/ui/overlay/PlayerOverlayModels.kt` | 547 | `VideoPlayerOverlayState/Actions` 等数据模型 | 参考 |
| `design-system/…/core/ui/AppIcons.kt` | 938 | 图标统一出口 | 观察 |
| `feature/video/screen/ContinuousPlayerTransitionPolicy.kt` | 120 | Inline↔Fullscreen 连续过渡减速器 | 是 |
| `feature/video/screen/VideoDetailPlatformPolicy.kt` | 1,214 | 全屏切换、方向请求、自动旋转策略群 | 是 |
| `feature/video/screen/PlayerAutoRotateObserver.kt` | 313 | 手机传感器自动旋转/手动竖屏保持释放 | 是 |
| `core/util/PlayerOrientationPolicy.kt` | 279 | 大屏/折叠内屏全屏、Tabletop 轴旋转抑制 | 参考 |
| `feature/video/ui/components/PlayerSelectionPopup.kt` 等 | — | 浮层（见 §5） | 是 |

入口：`VideoPlayerOverlay(state, actions, topBarExtraActions)`（`VideoPlayerOverlay.kt:487-506`）把 `LocalAppThemeConfig.liquidGlassEnabled` 覆写为 `config.playerGlassEnabled` 后转入 `VideoPlayerOverlayContent`（`:510`）。也就是说 BiliPai 同一套 overlay 同时服务 MD3 / Miuix / 玻璃三条材质路径；**Takanashi 只取行为规则，不取多材质分支**。

### 1.2 chrome 模式判定

`resolveVideoPlayerOverlayChromeMode(...)`（`VideoPlayerOverlayVisualPolicy.kt:159-180`，调用点 `VideoPlayerOverlay.kt:904-913`）产生两个布尔值，决定底栏分支与若干浮层形态：

```
simplifiedPortraitChrome =
    if (isFullscreen) !viewportIsLandscape && !singleVideoFullscreen
    else configurationIsPortrait
portraitFullscreenChrome =
    isFullscreen && simplifiedPortraitChrome &&
    !isInMultiWindowOrFloatingMode && viewportHeightDp >= 600   // 常量 :144
```

| 场景 | simplifiedPortraitChrome | portraitFullscreenChrome |
| --- | --- | --- |
| 内嵌 · 竖屏 | true | false |
| 内嵌 · 横屏 | false | false |
| 全屏 · 横屏视口 | false | false |
| 全屏 · 竖屏视口（普通手机、高 ≥ 600dp） | true | true |
| 全屏 · 竖屏视口但在自由小窗/分屏，或高 < 600dp | true | false |
| `singleVideoFullscreen` 的单视频全屏 | false | false |

后果：

- `portraitFullscreenChrome = true` 时，底栏走 `BottomControlBar.kt:296-365` 的竖屏全屏分支：进度条单独占 40dp 槽、按钮行用 `PortraitPlaybackControls`（`PortraitPlayerChrome.kt:159-306`）；底部 scrim 固定 **360dp**（`VideoPlayerOverlay.kt:1595`）。
- 中央播放键在竖屏全屏下不出现（`VideoPlayerOverlay.kt:2510` 的 `!portraitFullscreenChrome`）；底栏播放键显示条件为 `detailControls != null || hideCenterPlayback || portraitFullscreenChrome`（`:1426`）。
- `shouldShowBottomFullscreenToggle(isFullscreen, viewportIsLandscape, portraitFullscreenChrome)`（`VideoPlayerOverlayVisualPolicy.kt:182-186`）：全屏且非横屏视口、又不是竖屏全屏 chrome 时，**仍保留退出全屏按钮**（防止分屏/矮窗里退出入口被裁掉）。
- `portraitFullscreenChrome` 并不等于“手机竖屏全屏”：自由小窗/分屏/矮视口只保留精简竖屏布局。这个拆分是本次参照里很值得抄的边界处理。

### 1.3 scrim 与渐变

| 位置 | 高度 | 渐变（自上而下） | 证据 |
| --- | --- | --- | --- |
| 顶部 scrim · 内嵌 | `topScrimHeightDp` | `0f 透明 → 0.2f 黑 52% → 1f 透明`（**中段带**，不是从顶边压黑） | `VideoPlayerOverlay.kt:1561-1569` |
| 顶部 scrim · 全屏 | `topScrimHeightDp` | `黑 75% → 黑 10% → 透明` | `:1570-1578` |
| 底部 scrim | 竖屏全屏 **360dp**，否则 `bottomScrimHeightDp` | `透明 → 黑 10% → 黑 90%` | `:1592-1604` |
| 常驻底条 | 2dp | 轨道白 30%，进度用主题 accent | `PersistentProgressBar.kt:31-49` |

`solveVideoPlayerOverlayVisualPolicy(widthDp, compact)` 的 scrim 分档（`VideoPlayerOverlayVisualPolicy.kt:33-141`）：

| `widthDp` | top（普通 / compact） | bottom（普通 / compact） |
| --- | --- | --- |
| `< 600`（手机） | **140 / 105** | **200 / 150** |
| `600–839` | 152 / 114 | 220 / 165 |
| `840–1599` | 168 / 126 | 240 / 180 |
| `≥ 1600` | 200 / 150 | 280 / 210 |

> `compact` 来自设置项 `playerControlVisibility.compactPlayerChrome`（设置标题“精简播放按钮”，`VideoPlayerOverlay.kt:1071-1079`），**不是“内嵌模式”**。内嵌（非 compact）同样使用 140/200。

显示与动效：

- 顶部 scrim `AnimatedVisibility(visible = isVisible)`（`:1548-1551`）；底部 scrim `visible = isVisible && !tabletopDeckActive && detailControls == null`（`:1584-1587`）。
- 两者与下方 chrome 容器均用 `OverlayChromeFadeSpec` = `continuityTween(300ms)`（`VideoOverlayChromeMotion.kt:9-13`，300 来自 `PlayerControlGlass.kt:69` 的 `PLAYER_GLASS_VISIBILITY_DURATION_MS`）。
- 侧边锁键等用 `OverlayControlFadeSpec` = 200ms（`:2385-2386`）。

### 1.4 尺寸、圆键与命中区

| token | 值 | 证据 |
| --- | --- | --- |
| 圆形图标键（玻璃/通用） | **34dp** | `PlayerControlGlass.kt:123`（`PlayerGlassIconButtonSize`） |
| 顶栏按钮 | 玻璃 34dp / 原生 34dp | `TopControlBar.kt:1003-1009` |
| 顶栏快捷入口 | 34dp | `TopControlBar.kt:83` |
| 顶栏按钮槽宽/高、竖内边距 | 42dp / 34dp / 12dp（标题 16sp） | `TopControlBarLayoutPolicy.kt:13-18` |
| 底栏行高 | **34dp** | `PlayerControlRows.kt:38`（`PILI_PLAYER_BOTTOM_ROW_HEIGHT_DP = 34`） |
| 底栏上下内边距 | 12dp × 2 | `PlayerControlRows.kt:39`；`BottomControlBar.kt:384` |
| 底栏进度槽 / 间距 / 触控高 | 14dp / 7dp（compactInline 2dp）/ 32dp | `PlayerControlRows.kt:40-42`；`BottomControlBar.kt:379,390-398` |
| 底栏按钮宽（槽） | 横屏全屏 42dp，其余 35dp | `BottomControlBar.kt:260` |
| 底栏控件高 | 玻璃 34dp / 原生 30dp | `BottomControlBar.kt:250-252` |
| 底栏图标 | 默认 22dp；个别 18 / 24dp | `PlayerControlRows.kt:213`；`BottomControlBar.kt:542,589,603` |
| 顶栏互动图标 | 18dp | `TopControlBar.kt:277-328` |
| 顶栏返回图标 | 玻璃 15dp / 原生 20dp | `TopControlBar.kt:358` |
| 中央播放键直径 | 内嵌 **56dp** / 全屏 **72dp** | `VideoPlayerOverlay.kt:2520` |
| 中央键字形 | 直径 × **0.48** | `CenterPlaybackControl.kt:91` |
| 中央键底/边 | 黑 **38%** + 1dp 白 **18%** 描边 | `CenterPlaybackControl.kt:77-78` |
| 侧边锁定按钮（实际生效） | 34dp；非玻璃圆角方 r=8dp、底 `0x45000000`、图标 15dp；玻璃为透明圆 | `NativePlayerSideControls.kt:28-46,55-86`；`VideoPlayerOverlay.kt:2392-2397` |
| 其他侧键（截图等） | 同一 `PlayerSideButton`，默认图标 20dp | `NativePlayerSideControls.kt:55-62` |
| `PlayerChromeLayout`（全屏共用边距） | EdgePadding 12dp、CircularButton 40dp、SeekRow 32dp、ActionGap 8dp、FullscreenHeightScale 0.9 | `PlayerChromeLayout.kt:4-11` |

> ⚠️ 陷阱：`VideoPlayerOverlay.kt:1078` 把 `overlayVisualPolicy.lockButtonSizeDp` 覆写成 `PlayerChromeLayout.CircularButtonSizeDp`（40dp）、`lockIconSizeDp = 20`，但 `FullscreenLockButton`（`:423-443`）走 `PlayerSideButton` → `NativePlayerSideButton`，**两者都硬编码 34dp**，且 `lockButtonSizeDp/lockIconSizeDp/lockButtonCornerRadiusDp/lockButtonEndPaddingDp` 这些字段全仓无读取点。实际生效的是“34dp 圆角方 r8 + 图标 15dp（调用点显式传入）”。

命中区处理（值得抄的细节）：`PlayerControlTouchBounds(height, content)`（`PlayerControlSizing.kt:13-29`）用代理 `ViewConfiguration` 把 `minimumTouchTargetSize.height` 与 `LocalMinimumInteractiveComponentSize` 都压到槽高，使 30–34dp 的视觉按钮不会在竖直方向把触摸区扩进进度条/相邻行；水平方向保持系统默认。玻璃 dock 还会在自身命中区内消费拖拽（`PlayerControlGlass.kt:154-162`），避免视频手势穿透。

### 1.5 颜色

| 用途 | 值 | 证据 |
| --- | --- | --- |
| 通用图标/文字 | 白；`dimmed` 时 alpha 0.5 | `PlayerControlRows.kt:232-238` |
| 选中态 | 调用方传入 `selectedTint`（默认白，个别用主题 accent） | `PlayerControlRows.kt:215,235` |
| 中央播放键底 / 描边 | 黑 38% / 白 18%（1dp） | `CenterPlaybackControl.kt:77-78` |
| 锁定键底（非玻璃） | `Color(0x45000000)` | `NativePlayerSideControls.kt:34` |
| 顶部 scrim | 见 §1.3 | `VideoPlayerOverlay.kt:1562-1578` |
| 底部 scrim | 见 §1.3 | `:1597-1603` |
| 进度条 | 已播 = 主题 accent；缓冲 = 白 42%；未播 = 白 24% | `VideoProgressBar.kt:303-315,855-856` |
| 常驻底条 | 轨道白 30%；进度 = accent | `PersistentProgressBar.kt:31,35` |
| 错误遮罩 | 黑 72% | `VideoDetailPlaybackErrorNotice.kt:30` |
| 时间预览气泡 | 黑 90%（非玻璃） | `SeekPreviewBubble.kt:692` |

BiliPai 的 accent 取自 `AppContentColors.selectionAccent(...)`（预览默认 `0xFFFB7299`，`VideoProgressBar.kt:854`）。**Takanashi 不引入这些颜色值**：白/黑透明层与 42%/24% 等比例可借，主色一律换成 Takanashi 既有 M3 主题 token（见 #77 Decisions）。

### 1.6 动效

| 对象 | 时长 / 曲线 | 证据 |
| --- | --- | --- |
| scrim + 顶/底栏容器 | `continuityTween(300ms)`（全局 alpha 主曲线） | `VideoOverlayChromeMotion.kt:9-11`；`VideoPlayerOverlay.kt:1550-1551,1586-1587,1664-1665` |
| 侧边锁键 / 侧键 | `continuityTween(200ms)` | `VideoOverlayChromeMotion.kt:10-13`；`VideoPlayerOverlay.kt:2385-2386` |
| 控件平移（slide） | `continuityTween<IntOffset>(200ms)` | `VideoOverlayChromeMotion.kt:13` |
| 中央播放键 | `fadeIn/fadeOut(continuityTween(200ms))` | `CenterPlaybackControl.kt:63-68` |
| 播放↔暂停形变 | `animateFloatAsState` + `AppMotionTokens.spatialStandardSpec`；减少动态 → `snap()` | `AppMorphingIcons.kt:45-51` |
| 侧面板进出 | 入场 220ms、退出 180ms，按剩余进度缩放时长 | `PlayerDetailPanelMotion.kt:62-69` |

`continuityTween` 的曲线是 BiliPai 的全局 alpha 主曲线；Takanashi 没有这套 continuity 族，规格阶段应映射到自身 `MotionScheme` / 标准 easing（不照搬 token 名）。

### 1.7 自动隐藏

**默认值与配置**

- 默认超时 **4,000ms**：`rememberPlayerControlsAutoHide(4_000L)`（`VideoPlayerOverlay.kt:520-522`）。
- 可选 `LocalPlayerControlsTimeoutSeconds`：`-1 → null`（永不隐藏）；`8/15/30 → 对应秒`；其他 → 默认（`PlayerControlsAutoHide.kt:21-27`）。

**超时计算（`rememberPlayerControlsAutoHide`，`PlayerControlsAutoHide.kt:37-73`）**

1. 监听触摸探索开关：`AccessibilityManager.isTouchExplorationEnabled` + `TouchExplorationStateChangeListener`（`:42-47`）。
2. 焦点：`Modifier.onFocusChanged { focused = it.hasFocus }.focusGroup()`（`:48-49`）。
3. `blocked = focused || exploring || !window.isWindowFocused || lifecycle < RESUMED`（`:53`）；任一成立则 `timeoutMillis = null`（`:67`）。
4. 无障碍放大：`AccessibilityManager.calculateRecommendedTimeoutMillis(selected, containsIcons = true, containsText = true, containsControls = true)`，再 `coerceAtLeast(selected)`（`:55-65`）。
5. `canHide()` = `!focused && !exploring && window.isWindowFocused && lifecycle ≥ RESUMED`（`:69-72`）——**延时到点后再二次确认**。

**延时后的触发条件（`VideoPlayerOverlay.kt:1248-1281`）**

- `LaunchedEffect` keys：`isVisible, effectiveIsPlaying, isSeekScrubbing, playerMenuVisible, showCdnDiagnostics, danmakuComposerVisible, levelGestureActive, timeoutMillis`（`:1249-1258`）——任一变化都会取消并重排计时（即任何触摸/状态变化都会重置 4s）。
- 允许自动隐藏的纯谓词：`shouldAutoHideInlineControlsAfterDelay = controlsVisible && isPlaying && !isSeekScrubbing && !floatingPanelVisible`（`:460-467`），外层再排除 `danmakuComposerVisible / showCdnDiagnostics / levelGestureActive`（`:1260,1269`）。
- 到点后 `if (autoHide.canHide() && ... 同一个谓词)` 才调用 `onToggleVisible()`（`:1268-1278`）。

| 条件 | 是否隐藏 | 依据 |
| --- | --- | --- |
| 暂停（`!isPlaying`） | 否 | `:466` |
| 拖动进度中 | 否 | `:466`；`isSeekScrubbing` key |
| 任一浮层/面板打开（`playerMenuVisible`） | 否 | `:466`；`floatingPanelVisible`（`:1238-1243` 汇总 portraitMore/settings/danmaku/cast/endDrawer 等） |
| 控件获得焦点 | 否 | `PlayerControlsAutoHide.kt:53,70` |
| 窗口失焦 / 非 RESUMED | 否 | 同上 |
| 读屏或触摸探索开启 | 否（且超时可能被无障碍放大） | `:42-47,53,56-65` |
| 弹幕输入 / CDN 诊断 / 等级手势态度激活 | 否 | `:1260,1269` |
| 控件隐藏时仍在拖动 | 取消拖动（`shouldCancelSeekScrubWhenControlsHidden`） | `:469-475,1283-1293` |
| 锁定态 | 单独的 2s 规则，见 §1.8 | `VideoPlayerSectionEffects.kt:266-274` |

### 1.8 锁定态

**可见性**

- 顶/底栏容器：`showUpperPlayerChrome = chromeReady && isVisible && !isScreenLocked && !danmakuComposerVisible`；`showLowerPlayerChrome = chromeReady && (isVisible || tabletopDeckActive) && !isScreenLocked && !danmakuComposerVisible`（`VideoPlayerOverlay.kt:1545-1546`）。中央播放键 `showPlayerChrome` 取 `showLowerPlayerChrome`（`:1947`），同样被锁屏蔽。
- 锁定键条件：`isFullscreen && (showFullscreenLockButton || isScreenLocked) && (!simplifiedPortraitChrome || isScreenLocked)`（`VideoPlayerOverlay.kt:2382`）——横屏与竖屏全屏锁定后都只剩这个入口；其自身 `visible = (isVisible || tabletopDeckActive) && !danmakuComposerVisible`（`:2384`），300/200ms fade。
- 位置与外观：`Alignment.CenterStart`，先 `playerLockSafeArea(playerControlHorizontalInsets(...))` 再 `padding(start = 4.dp)`（`:2387-2393`）；`FullscreenLockButton(cornerRadiusDp = 8, iconSizeDp = 15)`（`:2392-2397`）。玻璃模式下为透明圆 + 34dp；原生模式为 34dp 圆角方 r8 + `0x45000000` + 15dp 图标（`NativePlayerSideControls.kt:28-46,63-66`）。
- 图标：锁定 `Icons.Outlined.Lock`，未锁 `Icons.Outlined.LockOpen`；状态与文案由 `resolveFullscreenLockButtonVisualState`（`VideoPlayerOverlay.kt:403-419`）产出。

**锁定后的行为（BiliPai 现状）**

- 锁定时顶/底栏、中央键、浮层全部不显示；触摸锁键只切换 `isScreenLocked`（`VideoPlayerSectionSuccessOverlay.kt:477-480`），由于此时 `showControls` 仍为 true，专用副作用会在锁定态下于 **2,000ms** 后自动把 `showControls` 置 false（`VideoPlayerSectionEffects.kt:266-274`）；手柄路径则在切换锁定时显式把 `showControls` 置 true（`VideoPlayerSection.kt:1694-1698`）。也就是：锁定后只可能短暂看到 scrim + 左侧锁键（随 `isVisible` 唤出），2s 后再隐去——**不是常驻锁键**（先验表述“只剩左中锁键”需按此细化）。
- 返回键：`LocalNavigationBackHandler(enabled = isFullscreen)` 内 `if (isScreenLocked) onUnlockHint() else onBack()`（`VideoPlayerSection.kt:3121-3129`）→ 锁定下返回只提示解锁，不退出全屏。
- 键盘：锁定下只接受“锁定/解锁”键位（`PlayerKeyboardPolicy.kt:102-109`）。
- 额外系统行为（Takanashi v1 **不抄**，仅记录）：锁定同时把 Activity 置为 `SCREEN_ORIENTATION_LOCKED` 并屏蔽截屏手势，退出全屏/PiP/竖屏全屏时自动清锁（`VideoPlayerSectionEffects.kt:275-302`；`VideoPlayerSectionPolicy.kt:1880-1884`）。

---

## 2. 顶栏

- 结构（`TopControlBar.kt:336-363`）：`Column` → 水平 cutout 内边距 → `playerControlTopSafeArea(...)` → 上下 padding（竖屏全屏 4dp、竖屏内嵌 8dp、其余 `policy.verticalPaddingDp = 12dp`，`:343-347`）→ `PiliHeaderSlots`：左（返回 34dp 圆键，玻璃图标 15dp / 原生 20dp；Home 可选）、中/标题、右（快捷入口、时钟、电量等）。
- 标题/状态按策略显隐：`resolveTopControlBarLayoutPolicy`（`TopControlBarLayoutPolicy.kt:21-36`）：`showTitle`（全屏总是显示）、`showStatus`、`showAudio`、`showCast`、`showEngagement`（仅全屏且有互动开关）、`showDislike` 等。`showTitle` 还支持竖屏全屏作者行（`TopControlBar.kt:218`）。
- 第二行互动区（`TopControlBar.kt:250-334`）：仅在非精简竖屏模式且有互动/侧栏入口时出现；横向可滚动；按钮为 34dp 圆键 + 18dp 图标 + 可选角标；玻璃模式下为独立间距（`padding(top = 6.dp)`、`spacedBy`），原生模式为 `Arrangement.End` 紧凑排列。属于 B 站互动能力，**Takanashi v1 不抄内容，只借图标 18dp / 圆键 34dp / 横向滚动策略**。
- 按钮实现：`HeaderButton`（`TopControlBar.kt:989-1025`）统一 34dp 方框（玻璃与原生都是 34dp，详见 §1.4），合并语义 + `contentDescription` + `selected`。
- 竖屏全屏时顶栏贴挖孔：`playerControlTopSafeArea` 在“全屏 + 竖屏”时用 `displayCutout` 顶 inset 代替状态栏 inset；横屏全屏时水平方向用左右 cutout 的较大值对称避让（`PlayerControlSafeArea.kt:20-55`）。这两条是可直接复用的安全区规则。
- Takanashi v1 取用：顶栏高度/内边距、34dp 圆键、18–20dp 图标、返回/标题/投屏/设置布局；不取互动行与音频/弹幕入口。

---

## 3. 底栏与进度条

### 3.1 底栏布局

两套分支（`BottomControlBar.kt`）：

1. **竖屏全屏分支**（`:296-365`）：外层 `Column`，先水平/底部安全区 padding（`:303-305`），再 8dp 竖 padding：
   - 40dp 高的进度条槽（`:307`），`PlayerControlProgressBar` 贴底 + `wrapContentHeight(Alignment.Bottom, unbounded = true)`（`:333-336`），高度策略覆写 `trackHeightDp = if (isSeekScrubbing) 5f else 2f`、`thumbIdleSizeDp = 0`、`thumbDraggingSizeDp = 12`（`:312-316`）。
   - `PortraitPlaybackControls`（`:342-363`）：播放/暂停 40×48dp、图标 24dp + 时间文本在左；右侧横向滚动工具区（每项 40×48dp、图标 22dp；倍速/画质为文字按钮 13sp Medium，最小 48dp 触控）；退出全屏固定在最右端 40×48dp，窄屏只让中间工具区滚动（`PortraitPlayerChrome.kt:267-305`）。
2. **常规分支**（内嵌/横屏/其它全屏，`:366-610`）：
   - 外层 `Column`，`windowInsetsPadding(playerControlHorizontalInsets(...))` + 12dp 竖 padding；进度槽 `height(progressSlotHeight.dp)`（有分段时 42dp，否则 14dp），`padding(bottom = progressGapDp)`（7dp，compactInline 2dp）（`:379-399`）。
   - 进度条策略覆写：`baseHeightWithoutChapterDp = 14`、`touchContainerHeightDp = 14`、**`trackHeightDp = 3.5f`**、`thumbIdleSizeDp = 14`、`thumbDraggingSizeDp = 14`（`:265-274`）。注意 3.5dp 是**恒定值**，不随拖动变化。
   - `PiliPlayerBar`：左右两组贴左右边；挤压时两组**整体等比缩放**（含命中变换，`PlayerControlRows.kt:155-198`）；内嵌横屏（`!isFullscreen && !compactInline`）时改为按每个按钮分配空隙（`:157-177`）；溢出时可把 QUALITY→SPEED 迁进“更多”（`resolveBottomActionOverflow`，`PlayerControlRows.kt:65-80`）。
   - 行高 34dp（`BottomControlBar.kt:452`）；左右 padding 各 10dp（`:451`）；进度条区域缺省再留 20dp 左右（`seekInsets`，`:386-388`）。

按钮接入顺序（常规分支，`:455-607`）：左组 = 播放键（`showPlayPauseButton`）→ 时间 → 上一集/下一集；右组 = 画质/热度/AI 超分/章节/选集/比例/翻译/字幕/倍速/竖屏详情/画质/剧场/全屏。Takanashi v1 只保留：播放/暂停（中央键隐藏时）、时间、选集、倍速、设置/更多、全屏。

### 3.2 自绘进度条

**绘制**（`VideoProgressBar.kt:695-793`）

- 用 `Spacer.drawWithCache` + `onDrawBehind` 自绘；`trackHeightPx = layoutPolicy.trackHeightDp.dp.toPx()`（`:411`）；`trackTop = (size.height - trackHeightPx) / 2`，垂直居中；轨道为圆角矩形（`CornerRadius(trackHeightPx / 2)`）。
- 核心三段绘制在 `design-tokens/…/MediaProgressTrack.kt:10-29` 的 `DrawScope.drawMediaProgressTrack`：先画未播整条（`inactiveColor`），再画 `width * bufferedFraction` 的缓冲段，最后画 `width * progressFraction` 的已播段；每段宽度 `coerceAtLeast(trackHeightPx)`，所以进度极小时仍是一个圆点。
- 调用参数：`activeColor = primaryColor`、`bufferedColor = 白 42%`、`inactiveColor = 白 24%`（`VideoProgressBar.kt:752-762`，色值 `:303-315`）；缓冲百分比与已播百分比各自 `resolveProgressFraction(ms, duration)`（`:753-757`）。
- 章节刻度：每个 viewPoint 画一条白 85% 竖线，scrub 时宽 2f、否则 1.5f（`:786-790`）；AB 循环/赞助段/热度脊线属于 B 站或进阶能力，**不抄**。
- 拇指：`thumbSizeDp = if (showSeekPreview) thumbDraggingSizeDp else thumbIdleSizeDp`（`:405-409`）；常规分支被覆写为恒定 14dp（`BottomControlBar.kt:271-272`）；竖屏全屏空闲 0dp、拖动 12dp（`BottomControlBar.kt:314-315`）。位置 `containerWidth * fraction - thumbSize / 2`，夹在 `[0, containerWidth - thumbSize]`（`:795-800`）；非玻璃时为 `primaryColor` 圆点（`:818-826`）。
- `VerticalHeightScale` / `compactInline` 等是 BiliPai 多形态适配；Takanashi 不需要。

**轨道高度现状（重要）**

| 位置 | 空闲 | 拖动 | 证据 |
| --- | ---: | ---: | --- |
| `VideoProgressBarLayoutPolicy` 默认（全宽度档） | 2dp | 2dp（无拖动字段） | `VideoProgressBarLayoutPolicy.kt:36,56,76,95` |
| 常规底栏（内嵌/横屏）覆写 | 3.5dp | 3.5dp（恒定） | `BottomControlBar.kt:270` |
| 竖屏全屏底栏覆写 | 2dp | 5dp | `BottomControlBar.kt:313` |
| `PortraitProgressBar`（独立组件） | `idleTrackHeightDp = 2` | `draggingTrackHeightDp = 5`（`animateDpAsState`） | `PortraitProgressBarLayoutPolicy.kt:29-30,49-50,69-70,88-89`；`PortraitProgressBar.kt:184-191` |

> #77 已定“进度条 3.5→5dp”。按 BiliPai 现状，3.5dp 只出现在常规底栏且不随拖动变粗；2→5dp 只出现在竖屏全屏分支与 `PortraitProgressBar`。如果 Takanashi 要统一成“空闲 3.5、拖动 5”，这是**对 BiliPai 现状的简化合并**，需在规格里写明（不冲突，但别声称是照抄）。

`PortraitProgressBar` 的另一套配色（白 30% 轨 / 白 55% 缓冲 / 白 90% 已播，`PortraitProgressBar.kt:317-345`）与 `VideoProgressBar` 的 42%/24% 不一致，Takanashi 只取一套（按 #77 取 42%/24%）。

### 3.3 拖拽预览（时间气泡）

- **只向上长、不顶按钮行**的机制：
  - 常规底栏/竖屏全屏的进度条都放在固定高度槽内（14dp / 40dp），进度条组件自身 `Modifier.align(Alignment.BottomCenter).wrapContentHeight(Alignment.Bottom, unbounded = true)`（`BottomControlBar.kt:332-336,437-442`）。`unbounded = true` 让子内容可按完整高度测量、贴槽底对齐，**多出来的高度向上溢出**，槽与按钮行位置不变（源码注释 `:437-438` 明确写了这一点）。
  - `VideoProgressBar` 的 `Column` 高度 = `baseHeightDp + previewAreaHeightDp`（`VideoProgressBar.kt:418-428`）；`previewAreaHeightDp` 由 `resolveVideoProgressPreviewAreaHeightDp` 计算：`maxOf(拖动容器高 − 基础高, 图片高 + 底部间距)`（`VideoProgressBarLayoutPolicy.kt:104-114`）；拖动容器高按分档 100/110/120/140dp（`:28,48,68,87`），即预览区约为 88–116dp 的可伸展空间。
- **时间气泡**：无缩略图时用 `SeekPreviewBubbleSimple`（`SeekPreviewBubble.kt:653-743`）：黑 90% 圆角 Surface；上方可选 `statusLabel`（10sp, 白 85%）；主行 `formatDuration(target/1000)`（粗体）；下方若 `target - current ≠ 0` 显示 `+Ns` / `-Ns` 差值（白/强调色，`MediaContrastPalette.Foreground`）。目标位置由 `resolveSeekPreviewTargetPositionMs(displayPositionMs, dragTargetPositionMs, isSeekScrubbing)` 决定（`BottomControlBar.kt:108-118`）；水平位置贴拇指中心并夹在容器内（`resolveSeekPreviewBubbleOffsetPx`，`SeekPreviewBubble.kt:227-238`；`Anchored` / 宽度未测量时 `Centered`，`VideoProgressBar.kt:898-914`）。
- 预览菱形/摆锤倾斜（拖动速度映射最大 3.5°/1.75°、松手 85ms 回正，`VideoProgressBar.kt:77-110`）属于风味动效，**不抄**。
- 精准拖动（fine scrubbing）会把底栏/底轨 130ms 淡出并切换成胶片时间轴（`VideoProgressBar.kt:371-404`；`BottomControlBar.kt:374-378`、`PortraitProgressBar.kt` 等），Takanashi v1 **不抄**。

### 3.4 常驻细条

- `PersistentBottomProgressBar`（`PersistentProgressBar.kt:24-52`）：`height(2.dp)`，轨道白 30%（`:31,35`），进度填色用 accent（`:28-30,45-49`）；`drawBehind` 里才调用 `progressProvider()` 读取进度（`:36-49`），避免每次采样触发重组/重排。
- 分数 `resolvePersistentProgressFraction(current, duration)`（`:15-20`）复用 `resolveProgressFraction`（0 时长/越界应夹取到 0..1）。
- 显示规则 `shouldShowPersistentBottomProgressBar(controlsVisible, isFullscreen, behavior)`（`VideoPlayerOverlay.kt:446-458`）：控件可见时永不显示；否则按 `ALWAYS_SHOW / ALWAYS_HIDE / ONLY_SHOW_FULLSCREEN / ONLY_HIDE_FULLSCREEN` 判定。挂载在 `VideoPlayerOverlay.kt:1608-1622`（且 `detailControls == null && !danmakuComposerVisible`）。
- 采样：`rememberVideoPlayerOverlayProgress` / `observeVideoPlayerProgress`（`VideoPlayerOverlayProgressState.kt:18-68`）在播放时定时取样，暂停时等 Player 事件；`STATE_ENDED` 时把 current/buffered 补到 duration（`:18-31`）。Takanashi 用 media3 `Player` 可直接沿用这一思路（事件驱动 + 必要时定时采样 + 绘制期惰性读取）。

---

## 4. 全屏与方向状态机

BiliPai 把“连续内嵌↔全屏动画相位”和“Activity 方向请求”分成两层。Takanashi v1 只需要手机路径，但建议保留同样的两层拆分，便于纯函数测试。

### 4.1 第一层：连续过渡相位（`ContinuousPlayerTransitionPolicy.kt`）

状态：`Inline, AwaitingLandscape, Fullscreen, AwaitingPortrait, Collapsing`（`:3-9`）。
方向请求：`None, Landscape, Portrait`（`:10-14`）。
事件：`Toggle, ExitFullscreen, EnterFullscreen, EnterPortraitFullscreen, CollapseFinished, OrientationChanged(isLandscape)`（`:16-23`）。
减速器：`reduceContinuousPlayerTransition(phase, event) -> (phase, orientationRequest)`（`:38-120`）。

**转移表**

| 当前相位 ↓ / 事件 → | `Toggle` | `EnterFullscreen` | `EnterPortraitFullscreen` | `ExitFullscreen` | `CollapseFinished` | `OrientationChanged(true)` | `OrientationChanged(false)` |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Inline | AwaitingLandscape / Landscape | AwaitingLandscape / Landscape | AwaitingPortrait / Portrait | AwaitingPortrait / Portrait | Inline | **Fullscreen** | Inline |
| AwaitingLandscape | AwaitingPortrait / Portrait | AwaitingLandscape / Landscape | AwaitingPortrait / Portrait | AwaitingPortrait / Portrait | AwaitingLandscape | Fullscreen | **Collapsing** |
| Fullscreen | AwaitingPortrait / Portrait | AwaitingLandscape / Landscape | AwaitingPortrait / Portrait | AwaitingPortrait / Portrait | Fullscreen | Fullscreen | Collapsing |
| AwaitingPortrait | AwaitingPortrait / Portrait | AwaitingLandscape / Landscape | AwaitingPortrait / Portrait | AwaitingPortrait / Portrait | AwaitingPortrait | AwaitingPortrait（不变） | **Collapsing** |
| Collapsing | **AwaitingLandscape / Landscape** | AwaitingLandscape / Landscape | AwaitingPortrait / Portrait | **Collapsing / None（幂等）** | **Inline** | **Fullscreen** | Collapsing |

要点（逐条对应代码）：

- `Toggle` 在 `Inline`/`Collapsing` 直接请求横屏、进入 `AwaitingLandscape`（`:52-58`），避免先展开再旋转；在 `AwaitingLandscape`/`Fullscreen` 进入 `AwaitingPortrait` 并请求竖屏（`:60-64`）；在 `AwaitingPortrait` 重复 `Toggle` 保持 `AwaitingPortrait`（`:66-69`）。
- `ExitFullscreen` 在 `Collapsing` 幂等（`:72-76`）；其它相位一律转 `AwaitingPortrait` 并请求竖屏。
- `CollapseFinished` 只在 `Collapsing` 回 `Inline`（`:84-89`）。
- `OrientationChanged(true)`：`AwaitingLandscape → Fullscreen`；此外**任何非 `Fullscreen` 且非 `AwaitingPortrait`** 相位（即 `Inline`、`Collapsing`）也直接落 `Fullscreen`（`:92-102`）——对应“系统自己转到横屏”的非按钮路径。`AwaitingPortrait` 收到横屏不变。
- `OrientationChanged(false)`：`AwaitingPortrait → Collapsing`；`Fullscreen` 或 `AwaitingLandscape` → `Collapsing`（`:104-115`）。
- 辅助谓词 `shouldKeepContinuousPlayerEnterPhaseWhilePortrait(phase, isLandscape) = !isLandscape && phase == AwaitingLandscape`（`:31-36`）：已经请求横屏但配置仍是竖屏时，不要把它误判成“用户转回竖屏”。

**Takanashi 版伪代码（建议）**

```text
enum class PlayerPhase { Inline, AwaitingLandscape, Fullscreen, AwaitingPortrait, Collapsing }
enum class OrientationRequest { None, Landscape, Portrait }

fun reducePlayerPresentation(phase, event): Decision =
  when (event) {
    Toggle -> if (phase in {Inline, Collapsing}) AwaitingLandscape(Landscape)
              else if (phase == AwaitingPortrait) AwaitingPortrait(Portrait)
              else AwaitingPortrait(Portrait)
    EnterFullscreen -> AwaitingLandscape(Landscape)
    ExitFullscreen  -> if (phase == Collapsing) Collapsing(None)
                       else AwaitingPortrait(Portrait)
    CollapseFinished -> if (phase == Collapsing) Inline(None) else phase(None)
    OrientationChanged(landscape = true) ->
        if (phase == Fullscreen || phase == AwaitingPortrait) phase(None) else Fullscreen(None)
    OrientationChanged(landscape = false) ->
        if (phase in {AwaitingLandscape, Fullscreen, AwaitingPortrait}) Collapsing(None) else phase(None)
  }
```

（上面是语义压缩，不是 BiliPai 源码逐字转写；测试矩阵以本节表格为准。）

### 4.2 第二层：全屏按钮与 Activity 方向请求（`VideoDetailPlatformPolicy.kt`）

`toggleVideoDetailFullscreen(...)`（`:366-507`）按场景分支：

1. **多窗/自由窗且非紧凑设备**（`:388-406`）：只切换窗口内全屏请求（`Default` ↔ `None`），`manualPortraitHoldActive = false`，方向请求 `UNSPECIFIED`——“大屏/多窗只隐系统栏不转屏”。
2. **orientation-driven 全屏 + 多窗 + 已在全屏**（`:407-423`）：FOLLOW_SYSTEM → 清 hold + `UNSPECIFIED`；否则 hold = true + `PORTRAIT`。
3. **非 orientation-driven 全屏**（`:425-466`）：只切全屏请求；退出时按 App 方向策略恢复（`LOCK_LANDSCAPE` 保持当前精确侧/SENSOR_LANDSCAPE；`AUTO + 紧凑 + FULLSCREEN VERTICAL` → `PORTRAIT`；原请求为横屏或 FULLSCREEN VERTICAL → `AUTO+紧凑+未开横屏适配` 时 `PORTRAIT`，否则 `UNSPECIFIED`）。
4. **已在全屏 → 退出**（`:468-487`）：
   - FOLLOW_SYSTEM：`manualPortraitHoldActive = false`，请求 `UNSPECIFIED`，直接返回。
   - 否则（手机默认 AUTO）：**无条件下 `manualPortraitHoldActive = true`**，请求 `PORTRAIT`，随后 `return`（不等到配置回调）。源码注释（`:478-480`）解释：若只在 `isLandscape` 时置位，退出瞬间配置短暂回竖会导致传感器在手机仍横持时立刻抢回横屏。
5. **进入全屏**（`:489-506`）：
   - `target = resolvePhoneFullscreenEnterOrientation(fullscreenMode, isVerticalVideo, preferPortraitForFlatFoldable) ?: SENSOR_LANDSCAPE`（`:625-639`：`NONE → null`；`VERTICAL → PORTRAIT`；`HORIZONTAL → SENSOR_LANDSCAPE`；`AUTO → 竖屏视频或展开态折叠偏好则 PORTRAIT，否则 SENSOR_LANDSCAPE`）。
   - 若目标是 `PORTRAIT` → 请求值记 `SingleVideoPortrait`，否则 `Default`；`manualPortraitHoldActive = false`；`applyPlayerRequestedOrientation(target)`（`:495-506`）。

> 所以“手机全屏键 = 请求 `SENSOR_LANDSCAPE`”是**默认路径**（`AUTO` + 非竖视频）；`VERTICAL` 全屏模式或竖视频会请求 `PORTRAIT`（即竖屏全屏）。Takanashi v1 按 #77 只做“竖屏点全屏 = 横屏 + 隐系统栏”，这等价于默认路径，但规格里最好明确不再保留 `FullscreenMode.VERTICAL` 这一类分支。

**系统栏**：`resolveVideoDetailSystemBarsVisibilityPolicy`（`VideoDetailPlatformPolicy.kt:104-145`）：全屏 → 状态栏+导航栏全隐；竖屏全屏 → 两者全隐（除非 `forceShowSystemBarsInPortrait`）；内嵌 → 仅按全局偏好隐状态栏、导航栏不隐。Takanashi 沿用既有 `WindowInsetsControllerCompat` 思路即可。

**返回目标**：`resolveVideoDetailLocalBackTarget(...)`（`VideoDetailBackPolicy.kt:12-33`）：

| 条件（按顺序） | 目标 |
| --- | --- |
| 竖屏全屏且非直接入口 | `EXIT_PORTRAIT_FULLSCREEN` |
| 横屏全屏且“返回显示评论”可用（视频加载后 `continuousPlayerPhase` 为 null 或 Fullscreen）→ 评论可见则 `NAVIGATE_BACK_KEEP_LANDSCAPE`，否则 `SHOW_LANDSCAPE_COMMENTS` | 评论路径（B 站能力，不抄） |
| `continuousPlayerPhase != null && != Inline`（过渡中也由播放器消费） | `EXIT_LANDSCAPE_FULLSCREEN` |
| 横屏全屏 | `EXIT_LANDSCAPE_FULLSCREEN` |
| 剧场模式 | `EXIT_THEATER_MODE` |
| 其它 | `NAVIGATE_BACK` |

锁定态的返回在展开层拦截（见 §1.8），不会走到这里。

### 4.3 传感器自动旋转与手动竖屏保持（`PlayerAutoRotateObserver.kt` + 策略函数）

**观测条件**（`shouldObservePhoneAutoRotate`，`VideoDetailPlatformPolicy.kt:1092-1121`；观察器外层还要求 `enabled && activity != null && RESUMED && windowFocused`，`PlayerAutoRotateObserver.kt:96-100`）：

- 系统自动旋转与应用自动旋转都关 → 不观察（`:1106`）。
- 应用自动旋转关且不在观察豁免（手动全屏/竖屏保持/全屏模式/折叠外屏）→ 不观察（`:1111-1112`）。
- 多窗或 PiP → 不观察（`:1113`）。
- 竖屏全屏（`isPortraitFullscreen`）→ 不观察（`:1115`）：竖屏沉浸不因重力横屏被踢出。
- 非紧凑设备、非 orientation-driven、`fullscreenMode == NONE/VERTICAL` → 不观察（`:1116-1119`）。

**传感器循环**（`PhoneAutoRotateSensorEffect`，`PlayerAutoRotateObserver.kt:142-222`）：

1. `orientation == ORIENTATION_UNKNOWN`、非 RESUMED、失焦、未启用 → 忽略（`:144-149`）。
2. 若 `manualPortraitHoldActive`（`:152-161`）：
   - 仅当 `shouldReleasePhoneManualPortraitHold(orientation, thresholds.portraitSnap)` 为真时调用 `onReleaseManualPortraitHold()`；
   - **无论是否释放都 `return`**，即 hold 期间不参与自动旋转。
   - `shouldReleasePhoneManualPortraitHold`（`VideoDetailPlatformPolicy.kt:1123-1133`）只在真正竖直回正 `0° ± snap`（含边界；`normalized ∈ [0, snap] ∪ [360-snap, 359]`，`:1135-1142`）时返回 true；`180°` 倒置不算（`:1128-1131` 注释：可能是横屏翻转中点）。
3. 若既非应用自动旋转也非手动全屏请求 → 直接 return（`PlayerAutoRotateObserver.kt:164-166`）。
4. 计算候选方向 `resolvePhoneAutoRotateRequestedOrientation(...)`（`VideoDetailPlatformPolicy.kt:873-934`）：
   - `isCurrentlyLandscape && exactLandscapeKeep != null` → 保持当前精确横屏侧（`LANDSCAPE`/`REVERSE_LANDSCAPE`，`useExactLandscapeSide` 时）或 `SENSOR_LANDSCAPE`；
   - `isCurrentlyLandscape && uprightPortraitStable && allowPortraitTransitions && !landscapeHoldEnabled` → **`PORTRAIT`**（物理回正自动退出横屏全屏）；
   - `!isCurrentlyLandscape && portraitStable && allowPortraitTransitions` → `PORTRAIT`（竖屏时 0° 或 180° 都保持竖屏）；
   - `!isCurrentlyLandscape && exactLandscapeEntry != null` → 进入横屏（精确侧或 `SENSOR_LANDSCAPE`）；
   - 否则 `null`。
   - `allowPortraitTransitions = shouldAllowPhoneSensorPortraitTransition(autoRotateEnabled, manualFullscreenRequested) = autoRotateEnabled && !manualFullscreenRequested`（`:1079-1082`）——刚点全屏按钮强制横屏时，手机可能还竖着，不允许传感器立刻把它判成“回正退出”。
   - 横屏侧边判定用范围包裹 `withinWrappedRange`（`:1153-1163`）：左/右侧进入窗口 `[landscapeEnterMin, landscapeEnterMax]` 与 +180°，保持窗口 `[landscapeKeepMin, landscapeKeepMax]` 与 +180°（`:1011-1031`）。`0°` 是进入竖屏的判定，`180°` 明确不当作竖屏（`:919-924` 注释）。
5. 防抖：`resolvePhoneAutoRotateTargetToApply(candidate, lastLandscapeAppliedAtMs, nowMs, lastPortraitAppliedAtMs)`（`:962-981`）与 `resolvePhoneAutoRotateRemainingSettleMs`（`:938-960`）：方向切换后 **500ms** 内（`PHONE_AUTO_ROTATE_LANDSCAPE_SETTLE_MS = 500L`，`:936`）不再应用反向方向，避免竖↔横震荡。若返回 null 则不请求。
6. 应用 `applyPlayerRequestedOrientation(target, displayContext)`（`PlayerOrientationPolicy.kt:173-197`；内部先过 `resolveEffectivePlayerRequestedOrientation`，`:154-166`）：
   - 目标是 `PORTRAIT` 且实际写入成功（返回 true）→ `onClearManualFullscreenRequest()`、`onSensorExitToPortrait()`，记录 `lastPortraitAppliedAtMs = now`，清空 `lastLandscapeAppliedAtMs`（`PlayerAutoRotateObserver.kt:197-203`）。
   - 目标是横屏类且应用成功 → 记录 `lastLandscapeAppliedAtMs`、清 `lastPortraitAppliedAtMs`；若 `shouldReleaseManualFullscreenRequestAfterSensorTarget(manualFullscreenRequested, target, autoRotateEnabled)` 为真（`:1084-1090`：应用自动旋转开、有手动全屏请求、目标为横屏类）→ `onClearManualFullscreenRequest()`；仅在应用自动旋转开启时回调 `onSensorEnterLandscape()`（`PlayerAutoRotateObserver.kt:204-221`）。即“传感器真正读到横屏姿态后，手动全屏意图释放，之后回正才恢复正常自动退出”。

**三档旋转灵敏度（实际值）**——`core/util/PlayerRotationSensitivity.kt:13-16`：

| 档位 | `portraitSnap`（0±） | `landscapeEnterMin..Max` | `landscapeKeepMin..Max` |
| --- | ---: | --- | --- |
| `STANDARD` 标准 | 25° | 60°..120°（对侧 +180°） | 40°..140°（对侧 +180°） |
| `STEADY` 稳重 | 15° | 70°..110° | 50°..130° |
| `SENSITIVE` 灵敏 | 35° | 50°..130° | 35°..145° |

> 先验写的“稳重 40–140 / 灵敏 60–120”与当前 main 不符，以本表为准。

**“横屏保持”开关（`landscapeHoldEnabled`）**：设置项注释见 `SettingsManager.kt:5224`（自动进入横屏后不随倾斜回竖屏，仅手动退出，默认关闭）；唯一影响点是 `resolvePhoneAutoRotateRequestedOrientation` 的 0° 退出分支（`VideoDetailPlatformPolicy.kt:922-924`）。**Takanashi v1 不引入该开关**（按 #77 要自动回正退出）。

**手动竖屏保持的完整链路（BiliPai 现状）**

```text
点全屏（手机 AUTO，orientation-driven）:
  target = PORTRAIT (若 VERTICAL/竖视频) 或 SENSOR_LANDSCAPE
  manualPortraitHoldActive = false
  phase: Inline → AwaitingLandscape（Toggle）
传感器读到横屏姿态:
  candidate = 精确横屏侧 / SENSOR_LANDSCAPE
  500ms 防抖后写入; 回调 onSensorEnterLandscape(); 清 manualFullscreenRequest
  配置变为横屏 → OrientationChanged(true) → phase = Fullscreen
点退出/返回（已全屏）:
  manualPortraitHoldActive = true; 请求 PORTRAIT
  phase: Fullscreen → AwaitingPortrait（Toggle）或 ExitFullscreen → AwaitingPortrait
配置变竖屏 → OrientationChanged(false) → phase = Collapsing → 动画结束 CollapseFinished → Inline
hold 期间传感器:
  仅当 0°±snap 判定为竖直回正 → onReleaseManualPortraitHold() → hold = false
  （之后恢复普通自动旋转；180° 不释放）
```

注意：`manualPortraitHoldActive` 时 `resolvePhoneVideoRequestedOrientation` 直接返回 `PORTRAIT`（`VideoDetailPlatformPolicy.kt:788-789`），且 `resolveEffectivePhoneAutoRotateEnabled = autoRotateEnabled && !manualPortraitHoldActive`（`:1066-1071`）。另有一个短命状态 `manualFullscreenRequested`（`shouldKeepManualFullscreenRequest`，`:641-649`；`ManualFullscreenRequestLifecycleEffect`，`:652-684`）用于“已请求但还没真正进入全屏”的兜底释放；Takanashi 若把“点全屏→横屏配置到达”做成单一状态机，可用 `AwaitingLandscape` 吸收它，不必再造一个布尔。

**横屏精确侧 / 供应商 ROM 兼容（慎抄）**：`resolvePhoneVideoRequestedOrientation`（`:686-855`）是一棵 170 行的方向决策树，处理 `LOCK_LANDSCAPE`、`FOLLOW_SYSTEM`、应用自动旋转关、精确横屏侧保持（`preserveCurrentExactLandscapeSideWhileFullscreen`，`:993-1009`）、`FULL_SENSOR` 等；`PlayerAutoRotateObserver.kt:235-312` 还有跨页面残留横屏锁的释放监听。Takanashi v1 不需要这些兼容层，只保留“竖屏全屏/横屏全屏/内嵌”三态和 0±25° 回正即可。

### 4.4 大屏 / 多窗 / Tabletop（仅作边界参考，Takanashi 不实现）

- `PlayerWindowOrientationPolicy.usesInWindowFullscreen = isFoldableCoverWindow && isLandscapeNaturalDisplay`（`PlayerOrientationPolicy.kt:24-25`）：横屏自然外屏的折叠机走“窗口内全屏”，全屏时只隐系统栏、不请求轴旋转。
- `resolveEffectivePlayerRequestedOrientation(requested, usesInWindowFullscreen, isTabletopPosture)`（`:154-166`）：上述两种情况下，凡是轴类请求（非 `UNSPECIFIED/LOCKED/BEHIND`）一律改回 `UNSPECIFIED`。`applyPlayerRequestedOrientation` 在写入前套用此函数并打日志（`:173-197`）。
- Tabletop（半折）布局策略 `resolvePlayerTabletopLayoutPolicy`（`:211-248`）：仅水平铰链 + `AppFoldPosture.Tabletop` 生效；上屏至少 200dp、下屏至少 180dp；上下分屏，控制条从铰链下缘起。`LocalTabletopVideoHostHeightDp` / `LocalTabletopLowerControlTopDp`（`:251-254`）注入布局。BiliPai 在 `VideoPlayerOverlay.kt:1541-1546` 等处给 Tabletop 常驻下半屏控制台。**Takanashi v1 按 #77 明确不做平板/折叠/多窗/PiP。**

### 4.5 给 Takanashi 的最小方向实现（建议）

```text
状态: phase: PlayerPhase, isFullscreen(配置), manualPortraitHold: Boolean,
      targetOrientation: Landscape | Portrait | None
交互:
  onFullscreenKey():
    if (fullscreen or phase == Fullscreen/AwaitingLandscape):
        phase = AwaitingPortrait; target = Portrait
        manualPortraitHold = true          // 等到传感器读到 0°±25° 才释放
        showSystemBars(); requestPortrait()
    else:
        phase = AwaitingLandscape; target = Landscape
        manualPortraitHold = false
        hideSystemBars(); requestSensorLandscape()
  onConfigOrientationChanged(isLandscape): phase = reducePresentation(phase, OrientationChanged(isLandscape))
  onTilt(deg):
    if (manualPortraitHold):
        if (isUprightPortrait(deg, snap = 25°)) manualPortraitHold = false
        return
    if (fullscreenLandscape && autoRotate && isUprightPortrait(deg, snap = 25°) && !awaitingLandscape):
        exitFullscreen()     // 请求 PORTRAIT；phase 经 reduce 收敛
  onBack():
    if (locked) showUnlockHint()
    else if (phase != Inline || fullscreen) requestExitFullscreen()  // reduce(ExitFullscreen)，Collapsing 下幂等
  onCollapseAnimationFinished(): phase = reducePresentation(phase, CollapseFinished)
```

`isUprightPortrait(deg, snap)` = `normalize(deg) ∈ [0, snap] ∪ [360-snap, 360)`，`ORIENTATION_UNKNOWN(=-1)` → false，180° → false。

---

## 5. 浮层形态

### 5.1 倍速 / 画质 / 比例

- 统一由 `PlayerSelectionPopup` 家族承载（`PlayerSelectionPopup.kt:64-80`）：`placement` 枚举 `CENTER / START / END / END_BOTTOM / ANCHOR_END`（`:60`）；默认 `maxWidth = 288.dp`、`maxHeight = 440.dp`、`minWidth = 120.dp`（`:70-74`）。
- 锚定行为：`ANCHOR_END` 时（`PlayerPopupGeometry.kt:49-101`）：
  - x = `anchor.right - popup.width`（RTL 镜像为 `anchor.left`）；
  - y 优先放锚点**上方**（`anchor.top - gap - height`），放不下则下方（`anchor.bottom + gap`），都放不下时选空间更大的一侧，最后夹进安全视口（`:85-90,98-101`）；
  - 视口 `resolvePlayerPopupViewport` 以安全窗口四边各缩 `gap = 4dp`，并以锚点上下可用高度限制 `maxHeight`（`:19-47`）；锚点先 `resolvePlayerPopupAnchorBounds` 夹回安全窗口（`:11-16`）。
  - 现实位置：按钮行靠近屏幕底部/右侧，所以效果就是“贴在锚点按钮的**上方并右对齐**”。
- 渡化：
  - 画质：`anchor = QUALITY.takeUnless { qualityInMore }`，`placement = if (anchor != null) ANCHOR_END else CENTER`（`VideoPlayerOverlay.kt:2254-2274`）；
  - 倍速：同理 `SpeedSelectionMenuDialog`（`:2277-2295`）；
  - 比例：`placement = if (simplifiedPortraitChrome) CENTER else ANCHOR_END`（`:2309-2311`）；
  - 底栏浮层（字幕/翻译/超分等）：`useControlAnchor = !simplifiedPortrait || bounds[menu] != null`（`BottomControlBar.kt:614-616`）——“精简竖屏/竖屏全屏”没有对应锚点时退化为居中。
- 玻璃分支会把最大宽进一步收窄到 `resolvePlayerSettingsMenuLayoutPolicy`：横屏 `min(280, screenW - 32)`、竖屏 `min(264, screenW - 32)`，下限 1（`PlayerSettingsMenuLayoutPolicy.kt:9-19`），即 **横屏 280dp / 竖屏 264dp**；原生分支保留调用方 `maxWidth`（288dp）。
- **Takanashi v1 建议**：只要“锚定按钮上方右对齐、放不下翻到下方、两侧留 4dp、超长可滚、宽上限约 280dp、竖屏无锚点时居中”这套规则；具体圆角/背景换成 Takanashi 的 M3 `Large` 圆角与 surface。
- 原生分支用 Compose `Popup` + 自算 `IntOffset`（`PlayerSelectionPopup.kt:126-140`），玻璃分支走 `AppGlassMenu`（`:96-125`）。Takanashi 用单一 `Popup` 实现即可。

### 5.2 更多 / 设置

- 竖屏“更多”：`PlayerSelectionPopup(placement = ANCHOR_END, anchorBounds = more 按钮 bounds)`（`VideoPlayerOverlay.kt:2774-2787`），项为 `PlayerSelectionItem`（可选标题/摘要/选中态）。
- 设置面板（`VideoSettingsPanel` → `PlayerNativeSettingsHost`，`PlayerNativeSettings.kt:71-165`）：
  - 玻璃：`AppGlassMenu`，`placement = ANCHOR_END（有来源）/ END（全屏）/ CENTER（内嵌）`（`:107-121`），宽度在全屏取侧栏宽度、否则 `danmakuPolicy.maxWidthDp - 24`。
  - 原生 + 横屏全屏且宿主提供面板视口：`PlayerDetailPanel` **右侧栏**（`:84-85,130-150`），宽度 `min(safe.width / 2, 500dp)`（`PlayerEpisodeMenuPolicy.kt:219-221`）。
  - 原生 + 其它：`DanmakuSettingsPanelHost` 的 Dialog/BottomSheet 外观，`DanmakuSettingsPanelHost.kt` 约 `:172-174`（`Dialog(usePlatformDefaultWidth = false)` + 按 anchor 贴底/贴右/居中，`:129-136`）；竖屏布局策略取 `BottomSheet`、贴底、宽 `min(400, screenWidth)`、高 `min(70% screenHeight, …)`（`DanmakuSettingsPanel.kt:199-216`）。
- **Takanashi v1**：设置走“竖屏 BottomSheet；横屏全屏可选右侧栏（宽 min(屏宽/2, 360dp)）或居中大 Sheet”，二选一由规格定；不需 BiliPai 的多材质分支。

### 5.3 选集 / 合集

- 横屏全屏：`PlayerDetailPanel` 右侧 `Popup`（`PlayerEpisodeMenu.kt:375-466`）。边界 `resolvePlayerPanelBounds`（`PlayerEpisodeMenuPolicy.kt:200-226`）：
  - 内嵌且横屏、播放器右侧还有空间 → 占播放器右侧（`:208-212`）；
  - 内嵌且竖屏、播放器下方有空间 → 占播放器下方（`:213-217`）；
  - 全屏横屏 → 右侧栏宽 `min(safe.width / 2, maxSideWidth=500dp)`（`:219-221`）；
  - 竖屏 → 底部面板高 `min(safe.height * 0.7, maxBottomHeight)`（`:222-225`）。
  - Popup 定位（`resolvePlayerPanelPopupPosition`，`:185-197`）：横向贴 `bounds.right - popupWidth` 并夹入窗口；竖屏按内容实际高度贴底，横屏保持顶部锚点。
  - 横屏侧栏入场/退出位移 + 系统返回/侧拖共享 `closeProgress`（`PlayerDetailPanelMotion.kt:41-90`）；侧栏可见时通过 `ReservePlayerPanelViewport`（`PlayerPanelViewport.kt:48-62`）让视频/控制栏读取同一右 inset（`resolvePlayerPanelVisibleEndInsetPx`，`:29-38`），避免右侧栏盖住底栏按钮。
- 列表内容（`PlayerEpisodeMenu.kt`）：
  - 初始 `LazyListState(initialFirstVisibleItemIndex = 当前集下标)`（`:122-123`），`LaunchedEffect` 再 `scrollToItem` 到当前集（排序切换时 `animateScrollToItem`）（`:133-142`）；另有显式“回到当前”动作（`:175-180`）。
  - 每行：`PlayerPanelMediaRow` 高 **110dp**（可订阅时 `heightIn(min = 110)`）；封面 **160×100dp**（`widthIn(max = 160.dp).height(100.dp)`，竖屏 `0.67f` 权重）；当前项文字色 `MaterialTheme.colorScheme.primary` + `FontWeight.Bold`，非当前 `onSurface` + Normal；整行 `semantics { selected = true }`（`:469-497,518-549`）。
- **Takanashi v1**：借“横屏全屏右侧栏 + 竖屏底部 Sheet（约 70% 高）+ 列表行 110dp / 封面 160×100 / 当前项 primary+Bold / 打开时滚到当前项”；不做拖拽关闭与预测性返回动画。

### 5.4 错误

- `VideoDetailPlaybackErrorNotice`（`VideoDetailPlaybackErrorNotice.kt:23-59`）：
  - 根 `Box.fillMaxSize().background(Color.Black.copy(alpha = 0.72f))`，内容居中；
  - `Column(padding = 16.dp, spacedBy = 12.dp)`，文案 `error.toUserMessage()`，`bodyMedium` 白色居中；
  - 重试按钮**条件显示**：`state.canRetry || RateLimited || GlobalCooldown || PlayUrlEmpty`（`:44-56`），因此不是永远“单个重试按钮”；文案按错误类型取不同字符串（`:49-53`）。
- Takanashi v1：黑 72% 全屏遮罩 + 居中错误文案 + 单个重试按钮（当可重试时）。这个尺寸与透明度可以直接用。

### 5.5 片尾下一集倒计时卡

BiliPai 有两个不同的“接下来”组件，别混：

1. **片尾倒计时卡 `EndScreenUpNextCountdownCard`**（`PlayerUpNextAndDrawerOverlays.kt:636-760+`）——对应“片尾下一集”：
   - 窗口 **8,000ms**（`END_SCREEN_COUNTDOWN_WINDOW_MS`，`:71`）；视频不足 30,000ms 不显示（`:72,96`）；剩余 1..8000ms 时显示 `ceil(remaining/1000)` 秒（`:91-100`）。
   - 显示条件 `shouldShowEndScreenNextCard`（`:102-120`）：开启、允许自动下一集、无下一页（分 P）、非 PiP、未锁定、未关闭、存在下一视频、有倒计时。
   - 尺寸：宽 **276dp**（紧凑 212dp），圆角 14dp（紧凑 10dp），padding 10dp，缩略图宽 88dp（紧凑 60dp）按卡片封面比例，间距 10dp（紧凑 7dp），标题 12sp/15sp line-height 最多 2 行（紧凑 11sp/13sp/1 行）（`:665-678`）。
   - 表面：非玻璃 `#141416` 92% + 1dp 白 12% 边；玻璃 `#151A24` 78% + 白 24%；阴影 8dp（`:654-686`）。
   - 内容：`即将播放 / 队列下一集 · Ns`（accent，SemiBold）+ 标题；底部两按钮取消 / 立即播放（权重 1 : 1.3）（`:717-760`）。
   - 动效：进场 `fadeIn(180ms) + slideInVertically { it / 3 }`；退场 `fadeOut(160ms) + slideOutVertically { it / 3 }`（`:647-650`）。
2. **右上角“接下来观看”提示 `NextWatchOverlay`**（`NextWatchOverlay.kt:44-172`）：5 秒窗口、右上角、卡片宽 236/300dp、仅 fade 120/100ms、暂停时事件驱动、最后 6.5s 每 250ms 轮询。与片尾倒计时不是同一物。**Takanashi v1 忽略。**
- **Takanashi v1**：片尾倒计时卡作为“可选参考”——若 #77 的“结束浮层”选择做倒计时卡，可借 8s 窗口、276dp、fade+上滑 1/3 与按钮权重；自动下一集逻辑本身不在本次范围内。

### 5.6 缓冲 / 中央加载

- `shouldShowBufferingIndicator(isBuffering, isQualitySwitching, playWhenReady, hasRenderedFirstFrame = true, suppressTransientOverlays = false)`（`VideoPlayerOverlay.kt:380-390`）：**未渲染首帧（`!hasRenderedFirstFrame`）不显示**；转场抑制时不显示；否则 `isBuffering && playWhenReady && !isQualitySwitching`。
- 中央播放键上的加载角标：`visible && loading` 时在圆键右上角偏移 (+6dp, -6dp) 放 20dp 缓冲指示（`CenterPlaybackControl.kt:96-102`）。Takanashi 可只保留“首帧前不显示缓冲”的规则。

### 5.7 手势 HUD（三皮肤）

- `GestureLevelOverlayStyle = Md3 / Ios / Miuix`（`GestureLevelOverlayPolicy.kt:29-40`）；按 `AppUiStyle`（MIUIX → Miuix）与 `AppTopTabPresentation`（TONAL_CAPSULE → Miuix、MOVING_CAPSULE → Ios、MATERIAL_UNDERLINE → Md3）选择（`:68-78`）；皮肤在布局、位置、图标族、动效上全不同（注释 `:30-32`）。**Takanashi 不做三皮肤**，只沿用/统一一套（纳入 #77 Not yet specified 的手势 HUD 细化项）。

---

## 6. 图标方案观察（只记录，不建议照搬）

- **不使用 `material-icons-extended`**：全仓 gradle 配置无 `material-icons-extended` 引用。BiliPai 用三个来源：
  1. 本地 Gradle 模块 `:material-icons`（`settings.gradle.kts:109`，依赖 `material-icons-core:1.7.8`，`material-icons/build.gradle.kts`）：`kotlin` 源码 **296 个 `.kt` 文件**，每个导出一个 `ImageVector` 扩展属性（共 296 个）：`filled` 74、`outlined` 179、`rounded` 21、`automirrored` 22（9 filled + 12 outlined + 1 rounded）。源码是 AOSP Apache-2.0 图标定义。`app` 与 `design-system` 均依赖该模块（`app/build.gradle.kts:503`、`design-system/build.gradle.kts:59`）。
  2. `miuix-icons`（`app/build.gradle.kts:500`、`design-system/build.gradle.kts:66`）供 MIUIX 材质用。
  3. Phosphor：`app/src/main/res/drawable/ph_*.xml` 共 **309** 个矢量；`core/ui/GlobalPhosphorIconPolicy.kt`（171 行）以 `canonicalKey → R.drawable.ph_*` 映射，共 **145 条分支、165 个去重 drawable**，支持 Regular/Fill 双态（`:20-171`）；仅在用户开启“全局 Phosphor 字形”时生效（`resolveGlobalPhosphorDrawableResolver`，`:7-13`）。
- **统一出口** `design-system/…/core/ui/AppIcons.kt`（938 行）：`object AppIcons`（`:143`）、`LocalAppPhosphorDrawableResolver`（`:411`）、`rememberAppPhosphorIconOrNull`（`:414-421`）、`rememberPlatformIcon(materialIcon)`（`:423-433`）以及几十个 `rememberApp*Icon()` 语义图标（`:435+`）。各业务只认 `AppIcons` / `rememberApp*Icon`，不直接散落图标导入。
- 观察：这套方案是为了同时服务 MD3 / Miuix / 玻璃三材质 + 全局字形替换，代价是自建模块与三套来源。**与 #77 决策一致：Takanashi 用 `com.composables:icons-material-symbols-rounded-filled-cmp:2.2.1`，不学 BiliPai 自建本地图标模块**。唯一可借的是“业务只通过统一图标出口引用”的组织方式。

---

## 7. 可抄性分级与对 Takanashi 的启示

### 7.1 直接抄（数值与规则，按 Takanashi 代码重写）

| 项 | 具体内容 | 证据 |
| --- | --- | --- |
| 控制层 token | 顶 scrim 140 / 底 200（手机）；竖屏全屏底部 360；34dp 圆键；18–20dp 白图标；底栏行高 34；`0x45000000` 锁键底 | §1.3–1.5 |
| 进度条 | 自绘三段（未播/缓冲/已播）、白 42% / 24%、圆角 `h/2`、最小宽度兜底；3.5dp（横屏底栏）与 2→5dp（竖屏全屏）任选其一或按 #77 统一 3.5→5；常驻 2dp + 轨道白 30% | §3.2, §3.4 |
| 预览气泡 | 只向上溢出（固定槽 + `wrapContentHeight(bottom, unbounded)`）；时间文本 + `±Ns` 差值；水平贴拇指并夹在屏内 | §3.3 |
| 中央播放键 | 56/72dp，黑 38% + 白 18% 1dp 边，字形 0.48×，200ms fade，可设默认隐藏；缓冲未出首帧不显示 | §1.4, §5.6 |
| 动效节奏 | 控件 200ms / scrim+栏 300ms；减少动态时直接切 | §1.6 |
| 自动隐藏 | 4s，暂停/拖动/浮层/焦点/失焦/非 RESUMED/读屏触摸探索不隐藏；`calculateRecommendedTimeoutMillis` 放大；到点二次确认；隐藏时取消拖动 | §1.7 |
| 锁定显隐 | 锁定隐藏顶/底栏/中央键/浮层；只留左中锁键入口；锁定下返回=提示；锁定态唤出后 2s 再隐 | §1.8 |
| 方向状态机 | `reduceContinuousPlayerTransition` 全部转移；`ExitFullscreen` 在 `Collapsing` 幂等；返回目标表 | §4.1, §4.2 |
| 回正与手动保持 | 全屏横屏时 `0±25°` 自动退竖；退出全屏后 `manualPortraitHold` 到 `0±25°` 释放；180° 不算；500ms 防抖 | §4.3 |
| 安全区 | 横屏全屏左右 cutout 取 max 对称；全屏竖屏用 cutout 顶 inset；锁定键避开手势区 | `PlayerControlSafeArea.kt:20-62` |
| 锚定 Popup | 上方右对齐、放不下翻下方、4dp 边距、竖屏无锚点居中；宽上限 280/264（或 288） | §5.1 |
| 错误遮罩 | 黑 72% + 居中文字 + 条件重试按钮 | §5.4 |

### 7.2 慎抄（只借思路，需裁剪/重设计）

| 项 | 原因 / 注意 |
| --- | --- |
| `PlayerDetailPanel` 尺寸（侧栏 `min(半屏, 500dp)`、竖屏 `70%` 高、内嵌占右侧/下方） | 可用作默认值，但 Takanashi 页面结构与 BiliPai 不同（无分 P/合集评论右侧联动）；需规格确认是否横屏全屏也做右侧栏 |
| 设置面板竖屏 `Dialog + BottomCenter` | Takanashi 已有 M3 `ModalBottomSheet` 风格，应换壳只留“贴底、宽 ≤ 400、高 ≤ 70%” |
| 侧栏与视频/控制栏共享右 inset（`ReservePlayerPanelViewport`） | 思路好（防止侧栏盖住底栏按钮），实现要按 Takanashi 布局重写 |
| `AppMorphingPlayPauseIcon` | 88 行、仅依赖 Compose `Path` + `animateFloatAsState`，可在 Takanashi 重写同算法（两段凸四边形插值 + 圆角描边）；不是直接拷贝文件 |
| 事件驱动采样 + 绘制期读进度 | `observeVideoPlayerProgress` + `drawBehind { progressProvider() }` 是可移植性能模式；需适配 Takanashi 现有 Player 封装 |
| `resolvePhoneAutoRotateRequestedOrientation` 的 500ms settle / 精确侧保持 | settle 可留；精确侧（LANDSCAPE vs REVERSE_LANDSCAPE）与供应商 ROM 兼容层不要 |
| `compactPlayerChrome` 精简模式 | BiliPai 的三档宽度策略可简化成单档 140/200；不必引入设置 |
| 竖屏全屏独立控制行（`PortraitPlaybackControls`：40×48 触控、工具区横向滚动、退出按钮固定最右） | 交互思路可借，但按钮集合按 Takanashi 重新裁剪；注意 40dp 宽 48dp 高高于其通用 34dp 圆键 |
| 片尾倒计时卡 | 作为“结束浮层”可选形态；8s/276dp/fade+slide 1/3 可选，自动下一集流程不在范围内 |
| `PlayerControlGlass` 触摸区消费拖拽 | “按钮区吃掉拖拽、不穿透给视频手势”的原则要保留；实现用普通 `pointerInput` 即可 |

### 7.3 忽略（明确不抄）

- GPL 源码与资源文件（包括 XML drawable、本地 `:material-icons` 图标定义、GPL 注释文本）；不引入 `miuix-*`、haze/液态玻璃渲染、`AppGlassMenu`、`PlayerControlGlass` 材质壳。
- B 站业务能力：弹幕（发送/渲染/设置/热词/高级弹幕）、画质/DASH/音轨/AI 字幕/翻译/AI 超分/热度图/章节分段/赞助跳过/AB 循环/投屏/播放信息调试面板/互动栏（点赞投币收藏）/评论区右侧抽屉。
- 平板/折叠屏/Tabletop 上下屏、多窗/自由窗内全屏、PiP、小窗 `MiniPlayerOverlay`、旧 `FullscreenPlayerOverlay`、`BottomRightControls`。
- 手势 HUD 三皮肤、长按加速、双击点赞、精确拖动胶片时间轴、缩略图预览帧、摆锤倾斜。
- 三渲染栈（MD3/Miuix/玻璃）并行分支、`PlayerChromeLayout.CircularButtonSizeDp=40` 这类被覆写后实际不生效的遗留字段。

### 7.4 对 Takanashi 的启示

1. **先纯函数、后 UI**：BiliPai 把 chrome 模式、自动隐藏谓词、进度几何、方向状态机、浮层几何都抽成了可测纯函数（并有大量 `*PolicyTest`），而 `VideoPlayerOverlay.kt` 膨胀到 5,060 行。Takanashi 重建时建议在播放页旁建 `ui/player/`（或 `player/ui/`）并拆出 `PlayerChromePolicy.kt`、`PlayerControlsAutoHide.kt`、`PlayerProgressPolicy.kt`、`PlayerPresentationReducer.kt`、`PlayerOverlayGeometry.kt` 等纯逻辑文件，先落 §8 的测试，再做 Compose。
2. **单状态源**：现状 `PlayerScreen.kt`（1,791 行）是纯文字按钮控制层（如 `:759-800,916-976` 的 `Button/Text`），全屏与旋转是两个独立按钮/布尔。重做时把 `phase / fullscreen / locked / controlsVisible / scrubbing / activePanel / manualPortraitHold / targetOrientation` 收进一个状态对象 + 纯 reducer，避免“全屏一个布尔、旋转另一个布尔、锁定第三个布尔”互相打架。
3. **34dp 视觉键 + 48dp 命中区**：BiliPai 靠 `PlayerControlTouchBounds` 把 30–34dp 视觉键包在槽高内，Takanashi 应在规格里明确“视觉 34dp 圆形 / 可点区域至少 48dp（不侵入进度条）”，否则 34dp 圆键在手机上偏小。
4. **颜色去 BiliPai 化**：所有黑白透明层比例可照抄，但 accent、选中色、面板底色、错误/结束浮层底色全部走 Takanashi 现有 M3 token（#77：M3 seed 默认绿、elevation 0、大圆角）。
5. **删除独立旋转按钮**后，`onFullscreenKey()` 的语义按 §4.5：竖屏→横屏+隐系统栏；横屏→竖屏+显系统栏+`manualPortraitHold`；锁定下不可用。物理回正 0±25° 自动退全屏与 `manualPortraitHold` 释放用同一个 `isUprightPortrait` 纯函数。
6. **进度条统一**：BiliPai 的 3.5dp 与 2→5dp 分裂来自两套 UI；Takanashi 只有一套 chrome，规格阶段在“全场景 3.5→5dp（#77 当前写法）”与“竖屏全屏 2→5dp、其余 3.5dp（BiliPai 现状）”之间选一个，并写进测试。
7. **进度条与预览向上溢出**用固定槽 + `wrapContentHeight(Alignment.Bottom, unbounded = true)`，这样按钮行位置不因拖动改变——这一条直接适配 Takanashi 的 `Column [进度槽, 按钮行]`，且不需要额外测量。
8. **不要把 `PlayerControlGlass`/多材质抽象带进来**：Takanashi 是单一 MD3 主题，BiliPai 里大量 `if (glass)` 分支在 Takanashi 只会增加负担。

---

## 8. 可移植纯函数测试契约清单

命名规则：左列是 Takanashi 建议函数名（放在 `ui/player/policy` 或等价包），中列是 BiliPai 对应实现，右列是最低必测用例。所有函数无 Compose/Android 依赖（角度/枚举/Int/Dp 用纯 Kotlin 值）。

| # | 建议 Takanashi 纯函数 | BiliPai 对应 | 必测契约 | BiliPai 现有测试（可对照，不照搬） |
| --- | --- | --- | --- | --- |
| 1 | `resolvePlayerChromeMode(isFullscreen, viewportLandscape, configPortrait, inMultiWindow, viewportHeightDp, singleVideo)` | `resolveVideoPlayerOverlayChromeMode`（`VideoPlayerOverlayVisualPolicy.kt:159-180`） | 6 种场景见 §1.2 表；竖屏全屏阈值 600dp（599 否 / 600 是）；多窗/自由窗即使够高也不启用 `portraitFullscreen`；`singleVideo` 时 `simplified=false` | `VideoPlayerOverlayChromeModePolicyTest.kt` |
| 2 | `shouldShowFullscreenToggle(isFullscreen, viewportLandscape, portraitFullscreenChrome)` | `shouldShowBottomFullscreenToggle`（`:182-186`） | 内嵌/横屏全屏 → 显示；竖屏全屏 → 不显示；竖屏全屏但处于多窗（`portraitFullscreenChrome=false`）→ 显示 | — |
| 3 | `resolvePlayerChromeMetrics(widthDp, compact)` | `resolveVideoPlayerOverlayVisualPolicy`（`:29-142`） | 四档边界 599/600、839/840、1599/1600；手机档 top 140/bottom 200，compact 105/150；字段单调 | `VideoPlayerOverlayPolicyTest.kt` |
| 4 | `resolveControlsTimeoutMillis(selectionSeconds, defaultMillis)` | `resolvePlayerControlsTimeoutMillis`（`PlayerControlsAutoHide.kt:23-27`） | `-1 → null`；8/15/30 → 8000/15000/30000；0/7/31 等无效 → default（4000）；default 保持原值 | `PlayerControlsTimeoutPolicyTest.kt` |
| 5 | `resolveControlsAutoHideState(timeout, focused, touchExploration, windowFocused, resumed, recommendedMs)` | `rememberPlayerControlsAutoHide` 的纯逻辑部分（`:53-72`） | 任一 blocked → null timeout；无障碍推荐值大于默认时取推荐值、小于时不低于默认（`coerceAtLeast`）；`canHide` 与 blocked 同源；恢复后重新给值 | `PlayerControlsTimeoutPolicyTest.kt` 仅覆盖超时取值，blocked/无障碍部分建议补测试 |
| 6 | `shouldAutoHideControls(visible, playing, scrubbing, panelVisible)` | `shouldAutoHideInlineControlsAfterDelay`（`VideoPlayerOverlay.kt:460-467`） | 全真→true；暂停/拖动/浮层/不可见任一 → false | `VideoPlayerOverlayPolicyTest.kt`（建议核对） |
| 7 | `shouldCancelSeekScrub(controlsVisible, scrubbing, tabletopVisible)` | `shouldCancelSeekScrubWhenControlsHidden`（`:469-475`） | 仅 `!visible && !tabletop && scrubbing` → true | — |
| 8 | `shouldShowPersistentProgress(controlsVisible, isFullscreen, behavior)` | `shouldShowPersistentBottomProgressBar`（`:446-458`） | 4 种 behavior × 可见/全屏 8 组；`controlsVisible=true` 永远 false | `PersistentProgressBarPolicyTest.kt`（部分） |
| 9 | `resolveProgressFraction(positionMs, durationMs)` 与 `resolvePersistentProgressFraction` | `PersistentProgressBar.kt:15-20` 等 | duration ≤ 0 → 0；负数 → 0；超过 → 1；正常比例线性；克隆/舍入边界 | `PersistentProgressBarPolicyTest.kt` |
| 10 | `resolvePersistentOverlayProgress(current, duration, buffered, playbackState)` | `resolvePlayerProgressSnapshot`（`VideoPlayerOverlayProgressState.kt:18-31`） | 非 ENDED 原样夹取 ≥ 0；`STATE_ENDED && duration>0` 时 current/buffered 补到 duration；duration ≤ 0 不补 | — |
| 11 | `resolvePlayerProgressLayout(widthDp)` / `resolvePortraitProgressLayout(widthDp)` | `resolveVideoProgressBarLayoutPolicy`（`VideoProgressBarLayoutPolicy.kt:21-101`）/ `resolvePortraitProgressBarLayoutPolicy`（`:21-101`） | 四档边界；手机档竖屏 `idle=2, dragging=5`；底栏覆盖 `trackHeight=3.5` 常量；所有宽度 thumb/height 合法非负 | `VideoProgressBarLayoutPolicyTest.kt`、`PortraitProgressBarLayoutPolicyTest.kt` |
| 12 | `resolveProgressPreviewAreaHeight(layout, hasChapter, imageHeightDp)` | `resolveVideoProgressPreviewAreaHeightDp`（`VideoProgressBarLayoutPolicy.kt:104-114`） | 预览区 ≥ `拖动容器高 - 基础高` 且 ≥ 52；有图时 ≥ `图高 + previewBottomPadding`；两者取大 | `VideoProgressBarLayoutPolicyTest.kt` |
| 13 | `resolveSeekPreviewPosition(displayPositionMs, dragTargetMs, scrubbing)` | `resolveSeekPreviewTargetPositionMs`（`BottomControlBar.kt:108-118`） | 拖动中用 dragTarget（≥0）；否则用 displayPosition | `BottomControlBarPolicyTest.kt` 等 |
| 14 | `resolveSeekPreviewBubbleOffsetPx(placement, thumbOffsetX, containerWidthPx, bubbleWidthPx)` | `resolveSeekPreviewBubbleOffsetPx`（`SeekPreviewBubble.kt:227-238`） | `Centered → 0`；容器比气泡窄 → 0；容器够宽时气泡中心夹在 `[half, width-half]` 内，结果对称 | `VideoProgressScrubbingPolicyTest.kt` 周边（建议单独补） |
| 15 | `resolvePlayPauseMorphTarget(isPlaying)` | `resolvePlayPauseMorphTarget`（`AppMorphingIcons.kt:29`） | 播放 → 1f、暂停 → 0f；UI 层进度 `coerceIn(0,1)` | — |
| 16 | `shouldShowPlayerBuffering(isBuffering, qualitySwitching, playWhenReady, hasFirstFrame, suppress)` | `shouldShowBufferingIndicator`（`VideoPlayerOverlay.kt:380-390`） | `!hasFirstFrame → false`；`suppress → false`；`qualitySwitching → false`；其余 = `isBuffering && playWhenReady` | `VideoPlayerOverlayPolicyTest.kt`（建议核对） |
| 17 | `resolveLockButtonState(locked)` / `shouldClearLock(fullscreen, pip, portraitFullscreen)` | `resolveFullscreenLockButtonVisualState`（`:403-419`）/ `shouldClearPlayerScreenLock`（`VideoPlayerSectionPolicy.kt:1880-1884`） | locked → LOCKED + highlighted；非 locked → UNLOCKED；退出全屏/PiP/竖屏全屏时清理锁 | 相关 UI 回归 `FullscreenLockButtonUiRegressionTest.kt`（androidTest） |
| 18 | `reducePlayerPresentation(phase, event)` 与 `shouldKeepEnterPhaseWhilePortrait(phase, landscape)` | `reduceContinuousPlayerTransition`、`shouldKeepContinuousPlayerEnterPhaseWhilePortrait`（`ContinuousPlayerTransitionPolicy.kt:31-120`） | §4.1 转移表全 5×7；`ExitFullscreen(Collapsing)` 幂等；`Toggle(AwaitingPortrait)` 不重新武装；`CollapseFinished` 只在 Collapsing 回 Inline；`OrientationChanged(true)` 从 Inline/Collapsing 也落 Fullscreen | `ContinuousPlayerTransitionPolicyTest.kt` |
| 19 | `resolvePlayerBackTarget(...)` | `resolveVideoDetailLocalBackTarget`（`VideoDetailBackPolicy.kt:12-33`） | 竖屏全屏→退出竖屏全屏；横屏全屏/过渡中→退横屏全屏；Collapsing 仍被消费；Inline→NAVIGATE_BACK；评论路径按 Takanashi 裁掉 | `VideoDetailPlatformPolicy` 相关测试 |
| 20 | `resolveFullscreenEnterOrientation(fullscreenMode, verticalVideo)` | `resolvePhoneFullscreenEnterOrientation`（`VideoDetailPlatformPolicy.kt:625-639`） | `NONE→null`；`VERTICAL→PORTRAIT`；`HORIZONTAL→SENSOR_LANDSCAPE`；`AUTO` + 竖视频→PORTRAIT，否则 SENSOR_LANDSCAPE | `VideoDetailFullscreenOrientationPolicyTest.kt` |
| 21 | `isUprightPortrait(tiltDegrees, snapDegrees = 25)` | `isPhoneOrientationUprightPortraitStable`（`:1135-1142`） | `-1(UNKNOWN)→false`；0→true；`±snap` 含边界 true；`±(snap+1)` false；180→false；359→true；`[0,360)` 包裹 | `PlayerRotationSensitivityTest.kt`、`VideoDetailFullscreenOrientationPolicyTest.kt` |
| 22 | `isPortraitStable(tiltDegrees, snap = 25)` | `isPhoneOrientationPortraitStable`（`:1144-1151`） | 0±snap 与 180±snap 都 true；90± 为 false | 同上 |
| 23 | `shouldReleaseManualPortraitHold(tiltDegrees, snap = 25)` | `shouldReleasePhoneManualPortraitHold`（`:1123-1133`） | 仅 0±snap true；180° 必须 false；UNKNOWN false | `VideoDetailFullscreenOrientationPolicyTest.kt` |
| 24 | `shouldAllowSensorPortraitTransition(autoRotate, manualFullscreenRequested)` | `shouldAllowPhoneSensorPortraitTransition`（`:1079-1082`） | `autoRotate && !manualFullscreenRequested`；刚点全屏（manual 仍有效）时 0° 不误退 | 同上 |
| 25 | `shouldReleaseManualFullscreenRequestAfterSensorTarget(manual, target, autoRotate)` | `shouldReleaseManualFullscreenRequestAfterSensorTarget`（`:1084-1090`） | manual=true、autoRotate=true、target 为任一横屏请求 → true；target=PORTRAIT/null → false；auto=false → false | 同上 |
| 26 | `resolveAutoRotateCandidate(tilt, isLandscape, allowPortrait, landscapeHoldEnabled, thresholds, useExactSide)` | `resolvePhoneAutoRotateRequestedOrientation`（`:873-934`） | 三档阈值表；横屏且 0°±snap → PORTRAIT（仅 allowPortrait 且 !landscapeHold）；横屏 180° 不退出；竖屏 0°/180° 保持 PORTRAIT；竖屏 90°± 进入横屏；keep 窗口内保持；窗口外可退出；横屏且 keep 命中 → 返回横屏侧；UNKNOWN→null | `VideoDetailFullscreenOrientationPolicyTest.kt`、`PlayerRotationSensitivityTest.kt` |
| 27 | `resolveAutoRotateTargetToApply(candidate, lastLandscapeAt, now, lastPortraitAt, settle = 500)` | `resolvePhoneAutoRotateTargetToApply` / `resolvePhoneAutoRotateRemainingSettleMs`（`:936-981`） | candidate null → null；距上次反向应用 < 500ms → null；≥ 500ms → candidate；从未应用 → 立即返回；相同方向不受限 | `VideoDetailFullscreenOrientationPolicyTest.kt` |
| 28 | `shouldObserveAutoRotate(autoRotate, compact, orientationDriven, mode, manualHold, multiWindow, pip, portraitFullscreen, fullscreen, manualFullscreen, systemAutoRotate)` | `shouldObservePhoneAutoRotate`（`:1092-1121`） | 系统/应用双关→false；应用关但 manual/hold/fullscreen 等豁免→可能 true；多窗/PiP/竖屏全屏/非紧凑/非 orientation-driven/NONE/VERTICAL→false | 同上 |
| 29 | `resolveEffectiveRequestedOrientation(requested, inWindowFullscreen, tabletop)` | `resolveEffectivePlayerRequestedOrientation`（`PlayerOrientationPolicy.kt:154-166`） | 普通设备原样；inWindow 或 tabletop 且轴请求（SENSOR_LANDSCAPE/LANDSCAPE/REVERSE_LANDSCAPE/PORTRAIT 等）→ UNSPECIFIED；UNSPECIFIED/LOCKED/BEHIND 原样 | `PlayerOrientationPolicyTest.kt` |
| 30 | `resolveRotationThresholds(sensitivity)` | `PlayerRotationSensitivity`（`PlayerRotationSensitivity.kt:13-16`） | STANDARD(25,60,120,40,140)、STEADY(15,70,110,50,130)、SENSITIVE(35,50,130,35,145)；非法值回退 STANDARD | `PlayerRotationSensitivityTest.kt` |
| 31 | `resolveSymmetricCutoutInset(cutoutLeft, cutoutRight)` / `shouldReserveTopInset(...)` | `SymmetricPlayerHorizontalInsets`、`playerControlHorizontalInsets`、`shouldReserveHiddenPlayerStatusBar`（`PlayerControlSafeArea.kt:20-55`） | 横屏全屏左右都取 `max(L, R)`；否则左右各取自身；全屏+竖屏 → 顶部用 cutout；非全屏 → cutout 顶；中间态按 statusBar 显隐分支 | `PlayerControlSafeAreaTest.kt` |
| 32 | `resolvePopupViewport(safeWindow, requestedMaxHeight, margin, anchor, gap)` / `resolvePopupOffset(viewport, popupSize, placement, anchor, ltr)` | `resolvePlayerPopupViewport` / `resolvePlayerPopupOffset`（`PlayerPopupGeometry.kt:19-47,49-101`） | 无锚点视口=safe−margin；有锚点 maxHeight 取上下可用高度较大者；`ANCHOR_END` 上方优先、放不下翻下方、都放不下取较大侧；x 右对齐并夹入；RTL 镜像；结果始终在视口内 | — |
| 33 | `resolvePlayerMenuMaxWidth(screenW, screenH)` | `resolvePlayerSettingsMenuLayoutPolicy`（`PlayerSettingsMenuLayoutPolicy.kt:9-19`） | 横屏 `min(280, W-32)`；竖屏 `min(264, W-32)`；下限 1；maxHeight = H-32 | — |
| 34 | `resolvePlayerPanelBounds(safe, player, fullscreen, landscape, maxSide, maxBottom)` | `resolvePlayerPanelBounds`（`PlayerEpisodeMenuPolicy.kt:200-226`） | 内嵌横屏占播放器右侧；内嵌竖屏占播放器下方；全屏横屏右侧宽 `min(safeW/2, maxSide)`；竖屏高 `min(0.7*safeH, maxBottom)`；无空间时回退全屏栏/全屏底 | — |
| 35 | `resolvePlayerPanelVisibleEndInset(playerRight, panelBounds, closeProgress, dragDistance)` | `resolvePlayerPanelVisibleEndInsetPx` / `resolvePlayerPanelEndInsetPx`（`PlayerPanelViewport.kt:29-44`） | closeProgress ≥ 1 或空界 → 0；随进度线性回归；取多面板最大左边界 | — |
| 36 | `resolveUpNextCountdownSeconds(positionMs, durationMs, windowMs = 8000)` / `shouldShowUpNextCard(...)` | `resolveEndScreenCountdownSeconds` / `shouldShowEndScreenNextCard`（`PlayerUpNextAndDrawerOverlays.kt:91-120`） | duration < 30000 → null；剩余 ≤0 或 >8000 → null；1..8000 → `ceil(remaining/1000)` 且 ≥1；卡片条件 8 项逐项取反测试 | — |
| 37 | `resolveNextWatchPollDelayMs(...)`（可选，不移植则删） | `NextWatchOverlay.kt:50-62` | 暂停/时长未知 → null；剩余 ≤6500 → 250ms；否则按倍速换算并夹在 500..60000ms | `NextWatchPollDelayPolicyTest.kt` |

> 建议 Takanashi 真正要写单测的至少是 #1、#3、#4、#6、#8、#9、#11、#12、#14、#16、#18、#19、#20、#21、#23、#24、#25、#26、#27、#28、#29、#30、#31、#32、#33、#36（与播放页 UI 重做 #77 直接相关），其余按最终形态取舍。

---

## 9. 证据索引

所有链接固定在基线 `e99326dd15bbffca47899d513a8682747a76859e`（`https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/<path>`）。行号为该 commit 内行号。

### 9.1 控制层与视觉

- [`VideoPlayerOverlay.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoPlayerOverlay.kt)（5,060 行）：入口 487-506；chrome 调用 904-913；视觉策略覆写 1071-1079；自动隐藏 effect 1248-1281；scrim 1548-1606；常驻条 1608-1622；chrome 容器 1662-1668；锁定键 2381-2399；中央键 2510-2527；倍速/画质/比例 2228-2313；更多 2774-2787。
- [`VideoPlayerOverlayVisualPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoPlayerOverlayVisualPolicy.kt)：29-142 分档；144 阈值；159-180 chrome 模式；182-186 全屏按钮。
- [`VideoOverlayChromeMotion.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoOverlayChromeMotion.kt)（13 行）：9-13。
- [`PlayerControlsAutoHide.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlsAutoHide.kt)：21-27、37-73。
- [`CenterPlaybackControl.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/CenterPlaybackControl.kt)：38-44、48-107。
- [`PersistentProgressBar.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PersistentProgressBar.kt)：15-52、55-80。
- [`VideoPlayerOverlayProgressState.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoPlayerOverlayProgressState.kt)：15-68。
- [`PlayerControlGlass.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlGlass.kt)：69、123、154-162。
- [`PlayerChromeLayout.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerChromeLayout.kt)：4-11。
- [`NativePlayerSideControls.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/NativePlayerSideControls.kt)：20-51、55-86。
- [`PlayerControlSizing.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlSizing.kt)：12-29。
- [`PlayerControlSafeArea.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlSafeArea.kt)：20-62。
- [`AppMorphingIcons.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/design-system/src/main/java/com/android/purebilibili/core/ui/components/AppMorphingIcons.kt)：29-31、39-126（88 行）。

### 9.2 顶栏 / 底栏 / 进度条

- [`TopControlBar.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/TopControlBar.kt)（1,037 行）：83、218、250-334、336-363、989-1025。
- [`TopControlBarLayoutPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/TopControlBarLayoutPolicy.kt)：4-19、21-36。
- [`BottomControlBar.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/BottomControlBar.kt)（700 行）：180、250-274、296-365、366-443、445-607、612-616。
- [`PortraitPlayerChrome.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PortraitPlayerChrome.kt)：159-306、309-333。
- [`PlayerControlRows.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PlayerControlRows.kt)：38-52、65-80、155-200、204-308。
- [`VideoProgressBar.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoProgressBar.kt)（916 行）：303-315、336-357、411、418-428、695-793、795-827、844-916。
- [`VideoProgressBarLayoutPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/VideoProgressBarLayoutPolicy.kt)：21-101、104-114。
- [`PortraitProgressBar.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PortraitProgressBar.kt)：184-196、317-345、414-446。
- [`PortraitProgressBarLayoutPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/PortraitProgressBarLayoutPolicy.kt)：29-30、49-50、69-70、88-89。
- [`MediaProgressTrack.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/design-tokens/src/main/java/com/android/purebilibili/core/ui/MediaProgressTrack.kt)（`design-tokens` 模块）：10-29。
- [`SeekPreviewBubble.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/SeekPreviewBubble.kt)：227-238、653-743。
- [`VideoPlayerSectionSuccessOverlay.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/section/VideoPlayerSectionSuccessOverlay.kt)：307-315（isVisible 组装）。

### 9.3 方向 / 全屏 / 锁定

- [`ContinuousPlayerTransitionPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/screen/ContinuousPlayerTransitionPolicy.kt)（120 行）：3-36、38-120。
- [`VideoDetailPlatformPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/screen/VideoDetailPlatformPolicy.kt)：83-145、360-507、603-649、652-684、686-855、857-871、873-934、936-981、983-1031、1066-1133、1135-1163。
- [`PlayerAutoRotateObserver.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/screen/PlayerAutoRotateObserver.kt)：67-233、235-246、253-312。
- [`PlayerOrientationPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/core/util/PlayerOrientationPolicy.kt)：12-29、51-64、67-99、148-166、173-197、208-254。
- [`PlayerRotationSensitivity.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/core/util/PlayerRotationSensitivity.kt)：13-16。
- [`VideoDetailBackPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/screen/VideoDetailBackPolicy.kt)：12-33。
- [`VideoPlayerSection.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/section/VideoPlayerSection.kt)：1299-1312、1688-1698、3111-3129。
- [`VideoPlayerSectionEffects.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/section/VideoPlayerSectionEffects.kt)：242-302。
- [`VideoPlayerSectionPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/section/VideoPlayerSectionPolicy.kt)：1880-1884。
- [`PlayerKeyboardPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/player/PlayerKeyboardPolicy.kt)：81-109。
- [`SettingsManager.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/core/store/SettingsManager.kt)：5224（横屏保持开关注释）。

### 9.4 浮层 / 图标 / 错误 / 片尾 / HUD

- [`PlayerSelectionPopup.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerSelectionPopup.kt)：60、64-80、87-95、126-140。
- [`PlayerPopupGeometry.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerPopupGeometry.kt)：11-16、19-47、49-101。
- [`PlayerSettingsMenuLayoutPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerSettingsMenuLayoutPolicy.kt)：9-19。
- [`PlayerNativeSettings.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerNativeSettings.kt)：71-165。
- [`DanmakuSettingsPanel.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/DanmakuSettingsPanel.kt)：199-216（通用面板宽高策略，被设置面板复用）。
- [`DanmakuSettingsPanelHost.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/DanmakuSettingsPanelHost.kt)：37-72、约 129-175。
- [`PlayerEpisodeMenu.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerEpisodeMenu.kt)：110-142、159-180、359-371、375-466、469-549。
- [`PlayerEpisodeMenuPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerEpisodeMenuPolicy.kt)：185-197、200-226。
- [`PlayerDetailPanelMotion.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerDetailPanelMotion.kt)：41-90。
- [`PlayerPanelViewport.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerPanelViewport.kt)：29-44、48-62。
- [`VideoDetailPlaybackErrorNotice.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/screen/VideoDetailPlaybackErrorNotice.kt)：23-59。
- [`PlayerUpNextAndDrawerOverlays.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/components/PlayerUpNextAndDrawerOverlays.kt)：71-120、636-760+。
- [`NextWatchOverlay.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/overlay/NextWatchOverlay.kt)：44-62、66-172。
- [`GestureLevelOverlayPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/feature/video/ui/gesture/GestureLevelOverlayPolicy.kt)：29-40、68-78。
- [`AppIcons.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/design-system/src/main/java/com/android/purebilibili/core/ui/AppIcons.kt)（938 行）：143、411、414-433、435+。
- [`GlobalPhosphorIconPolicy.kt`](https://github.com/jay3-yy/BiliPai/blob/e99326dd15bbffca47899d513a8682747a76859e/app/src/main/java/com/android/purebilibili/core/ui/GlobalPhosphorIconPolicy.kt)：7-13、20-171。
- 图标模块/依赖：`settings.gradle.kts:109`；`material-icons/build.gradle.kts`（296 个 `.kt`：74 filled / 179 outlined / 21 rounded / 22 automirrored）；`app/build.gradle.kts:500-503`；`design-system/build.gradle.kts:59,65-66`；`app/src/main/assets/licenses/phosphor_icons.LICENSE`（1,071 字节）；`app/src/main/res/drawable/ph_*.xml`（309 个）。

### 9.5 测试对照（BiliPai 现有，命名而非内容）

- `app/src/test/java/com/android/purebilibili/feature/video/ui/overlay/`：`VideoPlayerOverlayPolicyTest.kt`、`VideoPlayerOverlayChromeModePolicyTest.kt`、`PlayerControlsTimeoutPolicyTest.kt`、`BottomControlBarPolicyTest.kt`、`PersistentProgressBarPolicyTest.kt`、`VideoProgressBarPolicyTest.kt`、`VideoProgressBarLayoutPolicyTest.kt`、`PortraitProgressBarLayoutPolicyTest.kt`、`VideoProgressScrubbingPolicyTest.kt`、`VideoPlayerProgressObservationTest.kt`、`PlayerControlSafeAreaTest.kt`、`TopControlBarLayoutPolicyTest.kt`、`TopControlBarPolicyTest.kt`、`NextWatchPollDelayPolicyTest.kt` 等。
- `app/src/test/java/com/android/purebilibili/feature/video/screen/`：`ContinuousPlayerTransitionPolicyTest.kt`、`VideoDetailFullscreenOrientationPolicyTest.kt`、`PlayerRotationSensitivityTest.kt` 等；`core/util/PlayerOrientationPolicyTest.kt`。
- `app/src/androidTest/java/com/Android/purebilibili/feature/video/`（注意包名 `com.Android` 大写 A）：`BottomControlBarUiRegressionTest.kt`、`PlayerControlsUiRegressionTest.kt`、`FullscreenLockButtonUiRegressionTest.kt`（用例名如 `seekPreviewStaysAboveTrackWithoutMovingControlsAcrossOrientationsAndMaterials`、`playbackTargetAndGlyphStayAtViewportCenterAcrossAspectRatiosAndMaterials`、`lockRemainsReadableAndToggleableAcrossThemesAndMediaMaterials`）。

---

## 附录 A：与上一轮先验的差异（纠偏）

1. **compact 不是“内嵌”**：`105dp/150dp` 对应设置项“精简播放按钮”（`compactPlayerChrome`），内嵌默认仍为 140/200（`VideoPlayerOverlay.kt:1071-1079`；`VideoPlayerOverlayVisualPolicy.kt:117-141`）。
2. **3.5dp 与 2→5dp 的位置**：常规底栏把进度轨道覆写为恒定 **3.5dp**（拖动不变粗），竖屏全屏底栏才做 **2dp→5dp**；`VideoProgressBarLayoutPolicy` 与独立 `PortraitProgressBar` 的基础值都是 2dp→5dp（`BottomControlBar.kt:270,313`；`PortraitProgressBarLayoutPolicy.kt:29-30`）。#77 的“3.5→5dp”是对现状的统一化，不是原样照抄。
3. **锁定键实际 34dp，不是 40/48/34 混用**：`PlayerChromeLayout.CircularButtonSizeDp = 40` 与 `overlayVisualPolicy.lock*` 字段被写入但**无人读取**；生效路径硬编码 34dp，调用点传 `cornerRadius=8, iconSize=15`（`VideoPlayerOverlay.kt:1071-1079,2392-2397`；`NativePlayerSideControls.kt:28-46`）。
4. **三档灵敏度数值**：标准 `(snap 25, enter 60–120, keep 40–140)`、稳重 `(15, 70–110, 50–130)`、灵敏 `(35, 50–130, 35–145)`（`PlayerRotationSensitivity.kt:13-16`）。先验的“稳重 40–140 / 灵敏 60–120”不成立。另：0° 判定的 `uprightPortraitStable` 含边界（`±25` 含 25），180° 不算竖直。
5. **自动回正退出有两个门**：除 `allowPortraitTransitions = autoRotate && !manualFullscreenRequested`（`:1079-1082`）外，还有 BiliPai 专属的“横屏保持”开关（默认关，`:922-924`）；先验未提。另有 500ms 切换防抖（`:936-981`）与精确横屏侧保持（`:993-1031`），先验未提。
6. **手动竖屏保持由“退出全屏动作”置位，不一定由传感器置位**：`toggleVideoDetailFullscreen` 退出分支无条件 `hold=true`（FOLLOW_SYSTEM 策略除外）（`:468-487`）；释放只看 `0°±snap`（`:1123-1133`）。锁定无关。
7. **全屏键不一定请求 `SENSOR_LANDSCAPE`**：默认 AUTO 才是；`FullscreenMode.VERTICAL` 或竖视频会请求 `PORTRAIT`，`HORIZONTAL` 才是 `SENSOR_LANDSCAPE`（`:625-639,489-493`）。
8. **锁定态不是“只剩常驻锁键”**：锁键可见性跟 `isVisible` 走，锁定后唤出 2s 再由 `VideoPlayerSectionEffects.kt:266-274` 隐藏；且锁定还做了 `SCREEN_ORIENTATION_LOCKED` 与截屏屏蔽（`:275-302`），这些不建议抄。
9. **`BottomRightControls.kt` 是无调用者的死代码**；`FullscreenPlayerOverlay.kt` 仍被 `MainActivity.kt:1875` 的 MiniPlayer 展开路径使用（不是完全无引用）。
10. **错误遮罩的重试按钮是条件显示**（`canRetry || RateLimited || GlobalCooldown || PlayUrlEmpty`，`VideoDetailPlaybackErrorNotice.kt:44-56`），并非总是单按钮。
11. **“片尾下一集倒计时卡”在 `PlayerUpNextAndDrawerOverlays.kt:636+`**（`EndScreenUpNextCountdownCard`），不是 `NextWatchOverlay.kt`（后者是右上角 5s 窗口、236/300dp 的提示卡）。卡片宽度 276dp（紧凑 212dp），进场 `fadeIn(180)+slideInVertically(it/3)`，退场 `fadeOut(160)+slideOutVertically(it/3)`（`:647-665`），“8s 窗口/宽 276/上滑 1/3”属实。
12. **图标统计**：本地 `:material-icons` 是 **296** 个 `.kt`（不是约 310）；Phosphor drawable 有 **309** 个文件，映射策略 145 条分支引用 165 个去重资源（不是“约 150 个矢量”）。`AppIcons.kt` 位于 `design-system`（938 行），是统一出口。`Material Icons Extended` 确实未被引用。
13. **`TopControlBar` 图标大多 18dp，返回键玻璃 15dp / 原生 20dp**；“18–20dp”基本对，但底栏个别键是 22/24dp（`BottomControlBar.kt:542,589,603`）。
14. **UI 回归测试位于 `app/src/androidTest/java/com/Android/.../feature/video/`**（`com.Android` 大写），不是 `app/src/test`；`*PolicyTest` 在 `app/src/test`。先验列出的三个测试名都存在。
15. **内嵌顶部 scrim 是中段渐隐带（透明→52%→透明）**，全屏顶部才是从 75% 压到透明（`VideoPlayerOverlay.kt:1561-1578`）；直接照搬内嵌时很容易画成从顶边压黑。
16. **`PlayerControlRows.kt` 的底栏行高 34dp、`PlayerControlGlass.kt` 的圆键 34dp 是两回事**：常规分支原生按钮是 `槽宽×30dp` 圆角方 r8，玻璃才是 34dp 圆。

## 附录 B：未验证与风险

- 未构建 BiliPai、未在设备运行；所有结论来自对该 commit 的静态阅读（含少量既有测试文件/用例名）。
- BiliPai 更新频繁（基线次日即 2026-12-18 有 push）；任何引用必须带 commit SHA，实现票开工前应重新钉一次或直接以本文数值为规格来源。
- `PlayerNativeSettings`/`DanmakuSettingsPanelHost` 的 MD3 与 MIUIX 分支差异、`PlayerSelectionPopup` 玻璃分支的完整 `AppGlassMenu` 行为未逐行展开；Takanashi 不采用玻璃/Miuix，不影响本文的数值结论。
- BiliPai 的 `PlayerControlSafeArea`、`PlayerDetailPanel` 等依赖 Android `WindowInsets`/`PopupPositionProvider` 的组件，移植时需把纯逻辑抽出来测，不能直接复制 Compose 代码（GPL 与架构原因皆是）。
