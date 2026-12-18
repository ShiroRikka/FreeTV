# Kazumi 播放器、多源搜索与用户数据调研（GitHub issue #41）

> 目标落库位置：`docs/research/kazumi-player-and-userdata.md`（本文件先写在工作区外的临时路径，由主会话统一提交，避免子代理改动仓库）。
>
> 调研对象：`Predidit/Kazumi` 默认分支 `main`，提交 `67a846c2742ecf4c72048e70026e05b85e44aa3d`（2026-12-18，`chore(darwin): update media-kit for libmpv 0.7.0 (#2967)`），`pubspec.yaml` 版本 `2.5.0+20500`。方法：`gh api` 读取仓库文件树与源码原文（本地缓存副本在 `C:\Users\shiro\AppData\Local\Temp\wf-out\kazumi\f\`，路径与仓库 `lib/...` 一一对应；旧版本对比用 tag `1.8.6`、`1.0.0`）。下文行号均指该提交上的行号。
>
> 标记约定：**【源码确认】**＝直接读到实现；**【推测】**＝由命名/历史推断、无当前代码路径支撑；**【未找到】**＝检索后确认不存在或只存在于文档。
>
> 一句话结论：**Kazumi 2.5 的播放内核是 Predidit 分叉的 media_kit（mpv/libmpv）；所有"观看入口"都先经过 Bangumi 元数据条目，再由「播放来源」底部弹层对全部已装规则并发检索来选源/选线路；历史与追番用 Hive(`hive_ce`) 本地存储，历史进度每秒落盘、距结尾 5 秒内视为看完并归零；自动连播/续播/超分/手势齐全，但没有"按番剧记忆倍速"、没有"自动跳过片头片尾"、没有"追番更新提醒"；规则 JSON 里的 `muliSources`/`useWebview`/`useNativePlayer` 在当前 main 只是兼容字段，不参与运行时判断。**

---

## 0. 结论速览（给三张决策票）

| 议题 | Kazumi 现状（一句话） | 证据 |
|---|---|---|
| 播放内核 | media_kit（Predidit fork，mpv 系，含 avbuild 树外补丁）+ media_kit_video；所有播放逻辑只操作 `Player`/`NativePlayer` 的 mpv 属性 | `pubspec.yaml:95-104`、`README.md:208-210`、`player_playback_controller.dart:276-492` |
| 倍速记忆 | 只有**全局默认倍速**设置（0.25–3.0，默认 1.0），每次进入播放页套用；会话内改动不保存，不按番剧/集记忆 | `settings_keys.dart:76-77`、`player_controller.dart:196`、`constants.dart:168-181` |
| 断点续播 | 历史进度按「规则 × 番剧 × online/offline」存 `Map<episode, Progress>`；在线只在从历史/上次入口进入时带 offset，离线/缓存每集都用历史 offset | `video_controller.dart:275-290`、`video_page.dart:168-209`、`video_controller.dart:506-507` |
| 看完判定 | 无"已看完"布尔；写入时 `progress >= duration - 5s` 即把进度**归零**保存；从距结尾 5s 内起播时算"伪完成"，从头重播而非切下一集 | `constants.dart:183-185`、`history_repository.dart:207-211`、`player_playback_controller.dart:157-164` |
| 自动下一集 | 每秒轮询 `completed`；仅同线路 `episode+1`；无倒计时/取消；最后一集不动；解析失败停在错误页、不自动回退 | `player_item.dart:1114-1169`、`video_controller.dart:660-672` |
| 切口/续播失败提示 | 页面黑底错误组件「暂时无法播放」+ 具体原因；**唯一重试入口是顶栏刷新图标**；播放中解码/打开失败用 SnackBar 提示「加载失败, 请尝试更换其他视频来源」 | `video_page.dart:368-375,437-446`、`player_error_mapper.dart:1-15` |
| WebView 播放 vs 内置播放 | **当前 main 已不存在切换**：WebView 只用来嗅探/解析视频 URL，播放永远是 media_kit；`useWebview`/`useNativePlayer`/`muliSources` 都是 legacy 字段 | `plugins.dart:26-34,86-88`、`plugin_editor_page.dart:220-228`；旧版 1.8.6 见 `video_page.dart`(ref 1.8.6):657-681 |
| `muliSources` | 拼写固定的历史布尔字段（默认 true，规则仓仍带），**运行时无任何读取**；真正"多源"是弹层 `queryAllSource` 对全部已装规则 `Future.wait` 并发检索 | `plugins.dart:86,127`、`plugin_search_service.dart:63-77`、`source_sheet.dart:66` |
| 多源结果展示 | 按**已装规则的配置顺序**分组；每组有独立状态（检索中/成功 N 个/无结果/检索失败/需要验证）与独立菜单（改检索词、用别名、重试、浏览器打开）；首个有结果的组自动展开预览 1 条 | `source_sheet.dart:178-218`、`source_sheet_view.dart:23-30,85-90,270-504` |
| 追番/收藏模型 | Hive box `collectibles`，key=`bangumiItem.id`，字段：整份 `BangumiItem` 快照 + `time` + `type`(0–5)；变更另记 `collectchanges` 供同步 | `collect_module.dart:7-34`、`storage.dart:154-162` |
| 更新提醒 | **未实现**：README 路线图未勾选，全仓搜「提醒」只命中 README；追番列表无新集提示，元数据只在进详情页刷新或手动同步时更新 | `README.md:68`、`gh search code "提醒"` 仅命中 README |
| 番剧元数据 | Bangumi 开放 API：搜索/目录走 `api.bgm.tv`，时间表/详情/趋势走 `next.bgm.tv`，可选镜像 `api.kazumi.fyi`；所有入口拿到的都是 `BangumiItem`，详情页只做增量刷新，失败保持路由传入的快照 | `api_endpoints.dart:35,48,60,83,88,102`、`bangumi_api.dart:309-375`、`info_page.dart:75-80,295-316` |

---

## 1. 播放器

### 1.1 内核 / 库

- **【源码确认】Flutter + media_kit，且是项目作者自己的 fork**：
  - `pubspec.yaml:95-104`：
    ```yaml
    media_kit:
      git:
        url: https://github.com/Predidit/media-kit.git
        ref: cb24ad3ba9b3095ff1f6737d756a5f67cdb0796b
        path: ./media_kit
    media_kit_video:
      git:
        url: https://github.com/Predidit/media-kit.git
        ref: cb24ad3ba9b3095ff1f6737d756a5f67cdb0796b
        path: ./media_kit_video
    ```
  - `README.md:208-210`：「本项目跨平台媒体播放能力来自 media-kit」「本项目使用了来自 avbuild 的树外补丁实现非标准视频流播放」。`.gitmodules` 里另有子模块 `fastlane/.libmpv-android-video-build`（`Predidit/libmpv-android-video-build`），与 libmpv 构建有关。
  - 当前 HEAD 提交就是 `chore(darwin): update media-kit for libmpv 0.7.0 (#2967)`，说明内核版本跟随 libmpv 0.7.0。
- **【源码确认】没有自研解码/渲染层**；全部通过 `Player`、`VideoController`、`NativePlayer` 直接写 mpv 属性：
  - 创建：`player_playback_controller.dart:297-306` `Player(configuration: PlayerConfiguration(bufferSize: cachePolicy.bufferSize, osc: false, logLevel: ..., adBlocker: adBlockerEnabled))`。
  - 渲染：`:419-428` `VideoControllerConfiguration(vo: videoRenderer, enableHardwareAcceleration: hAenable, hwdec: hAenable ? hardwareDecoder : 'no', ...)`；Android `vo=auto` 时 SDK ≥ 34 用 `gpu-next`，否则 `gpu`（`:391-411`）；渲染器为 `mediacodec_embed` 时强制硬解并关超分（`:413-417`）。
  - 关键 mpv 属性（`:335,343,347-360,462-467`）：`demuxer-cache-dir`、`af=scaletempo2=max-speed=8`（倍速不破音）、`volume-max=100`、`ao=opensles|audiotrack`、`http-proxy`、`demuxer-lavf-format=hls`（规则声明 HLS 时）。
  - 缓冲：`playback_cache_policy.dart:20-21` 默认 `1500MB`，低内存模式 `2MB` 写入 `demuxer-max-bytes`/`demuxer-max-back-bytes`；策略 `auto/always/never`（`low_memory_mode.dart:3-35`），auto 仅在「非本地 + 计费网络」生效并 toast（`player_playback_controller.dart:478-480`）。
  - 后台节流：`setPrefetchSuspended` 在 Android 后台把 `cache-secs` 置 0、`demuxer-readahead-secs` 置 0（`:249-274`），由生命周期回调触发（`player_item.dart:159-181`）。
- **【源码确认】单实例、切换即重建**：`PlaylistMode.none`（`:429`）；切集时先 `playerController.stop()`（`video_controller.dart:434`）→ `PlayerPlaybackController.stop()`（`:640-653`）dispose 旧 Player 再异步创建新的。
- 其它播放相关依赖（`pubspec.yaml`）：`canvas_danmaku`（弹幕层，:58）、`flutter_volume_controller`（:38）、`screen_brightness_*`（:66-69）、`audio_service` + fork 的 `audio_service_mpris`/`audio_service_win`（:39-45，媒体通知/后台音频）、`dlna_dart`（投屏）、`flutter_inappwebview_*` / `webview_windows` / `webkit_webview`（WebView 解析与验证码）、`window_manager`（桌面全屏/画中画）。

### 1.2 播放能力清单

| 能力 | 结论 | 行为与证据 |
|---|---|---|
| 单击 | 支持 | 触屏/手写笔：切换控制栏显隐（`shouldToggleControllerOnPrimaryTap` → `_toggleVideoController`）；桌面鼠标：播放/暂停（`player_pointer_interaction.dart:5-11`、`player_item.dart:493-502`） |
| 双击 | 支持 | 桌面鼠标（非触控、非 PiP）：切换全屏；移动端/触屏：播放暂停（`player_pointer_interaction.dart:13-21`、`player_item.dart:504-514,1397-1406`） |
| 横向拖动 | 支持 | 进度拖拽预览，松手落点；`180000/屏宽` ms 每像素；手指拖到视图边缘视为取消（`player_gesture_detector.dart:39-62`、`player_item.dart:1507-1537`） |
| 垂直拖动（亮度/音量） | 支持，可关 | 左半屏调亮度（`ScreenBrightnessPlatform.setApplicationScreenBrightness`），右半屏调音量；受设置 `brightnessVolumeGesture`（默认 true）控制（`player_item.dart:1538-1588`、`settings_keys.dart:548-551`） |
| 长按倍速 | 支持 | 长按画面临时切到 `longPressPlaySpeed`（设置项「长按倍速」`defaultShortcutForwardPlaySpeed`，默认 2.0），松手恢复（`player_item.dart:1407-1425`、`player_settings.dart:464-472`、`settings_keys.dart:81-84`） |
| 倍速档位 | 0.25–3.0 共 12 档 | `constants.dart:168-181` `defaultPlaySpeedList`；「倍速」菜单 + 快捷 `speed1/2/3`、`speedup/speeddown`（`player_item.dart:373-377`、`player_item_panel.dart:702-709`） |
| 倍速记忆 | **仅全局默认倍速** | 每次 `PlayerController.init` 读 `SettingsKeys.defaultPlaySpeed`（默认 1.0）：`player_controller.dart:196`；设置页「默认倍速」滑条 0.25–3（`player_settings.dart:453-463`）；会话内改倍速不写回。**没有按番剧/线路/集记忆**（全仓无相关 key） |
| 自动下一集 | 支持，默认开 | `autoPlayNext` 默认 true（`settings_keys.dart:239-243`）；实现见 §1.5 |
| 断点续播 | 支持，默认开 | `playResume` 默认 true（`settings_keys.dart:244-248`）；设置页标题「自动跳转 / 跳转到上次播放位置」（`player_settings.dart:326-338`）；见 §1.4 |
| 全屏/横屏 | 支持 | 移动端全屏=`setPreferredOrientations([landscapeLeft, landscapeRight])`、退出恢复 `[]`；桌面=`windowManager.setFullScreen`（`display_mode_service.dart:17-33`）。全屏是显式状态并加 `LocalHistoryEntry`（系统返回先退全屏）；类注释写明旋转不会产生该状态（`video_fullscreen_controller.dart:6-94`）。入口：底部全屏按钮、桌面双击、快捷键 `fullscreen`/`exitfullscreen` |
| 播放比例 | 4 种 | 自动/裁切填充/拉伸填充/4:3（`player_aspect_ratio.dart:3-44`），底部「视频比例」菜单（`player_item_panel.dart:710-714`） |
| 音量/静音 | 支持 | 桌面：`player.setVolume` 且持久化 `defaultVolume`、`playerMuted`；移动：写系统音量（`FlutterVolumeController`）并隐藏系统音量条（`player_controller.dart:97-166,233-279`），外部音量键变化同步回 UI（`:259-275`） |
| 亮度 | 移动端支持 | 应用级亮度，退出页面 `resetApplicationScreenBrightness`（`video_page.dart:226-230`、`player_item.dart:1026-1031`） |
| 超分辨率 | 支持（Anime4K shader） | `setShader` 用 mpv `change-list glsl-shaders set`：关闭/效率档（Anime4K S/M）/质量档（VL）；着色器类型 片段(fragment)/计算(compute，compute 仅 Win/Linux/Android 可选)；默认关（storage 1）（`player_super_resolution.dart:3-72`、`player_playback_controller.dart:494-548`、`player_item.dart:858-905`）；Android `mediacodec_embed` 不支持会弹兼容性提示（`player_item.dart:861-884`） |
| 跳过片头片尾 | **未找到** | 只有固定「快进」：按钮/快捷键 `skip` = `seekBy(buttonSkipTime)`，默认 80 秒，长按按钮可改；键盘方向键跳 `arrowKeySkipTime` 默认 10 秒（`player_item.dart:370,452-470,571-575`、`player_item_panel.dart:415-430`、`settings_keys.dart:91-98`）。全仓搜「片头」无结果，无 OP/ED 识别或标记 |
| 画中画 | 支持 | 桌面：`PipUtils.enterDesktopPIPWindow`；Android：系统 PiP，带动作 play_pause / toggle_danmaku / forward(=skipOP 80s)，设置项「自动进入画中画」（`player_item_panel.dart:848-872`、`player_item.dart:213-339,1217-1244`、`settings_keys.dart:406-409`） |
| 后台播放 | 支持（可选） | `backgroundPlayback` 默认 false；关时退后台自动暂停并停预读，开时继续播并靠 `AudioController` 维护媒体会话（`player_item.dart:159-181,606-672`、`settings_keys.dart:456-459`） |
| 弹幕 | 支持 | `canvas_danmaku` 的 `DanmakuScreen` 叠层，按位置流逐条发射；按集自动加载，失败 toast「弹幕加载失败，可手动检索」；手动检索入口 `showDanmakuSwitch`（`player_item.dart:1080-1112,1171-1179`、`video_controller.dart:541-576`） |
| 广告过滤 | 规则级/全局强制 | `adBlockerEnabled = forceAdBlocker || currentPlugin.adBlocker` 传入 `PlayerConfiguration.adBlocker`（`video_controller.dart:619-640`、`player_playback_controller.dart:278,303`） |
| 截图 | 支持 | 原生 `safeScreenshot(format:'image/png')`；移动端直接存相册，桌面端进候选图库挑选（`player_playback_controller.dart:655-662`、`player_item.dart:738-847`） |
| 投屏/外部播放器 | 支持 | 菜单「远程投屏」(dlna_dart，本地播放或带 referer 规则拒绝并提示)、外部播放器（`player_item_panel.dart:913-937`、`external_player.dart`） |
| 自动播放 | 支持 | `autoPlay` 默认 true → `player.open(..., play: autoPlay)`（`player_playback_controller.dart:469-473`、`settings_keys.dart:234-238`） |
| 一起看 SyncPlay | 支持 | 独立的 `PlayerSyncPlayController`，非本票重点（`player_controller.dart:55-66`） |

### 1.3 播放页与选集页：交互与信息层级

**布局只有两态**（`video_page_layout.dart:5-60`）：
- `fillsWindow = fullscreen || isPip || 宽 > 高`。不满足（竖屏非全屏）时：上方 `AspectRatio(16/9)` 播放器，下方 `Expanded(tabs)` 直接铺开「选集/评论」标签页。
- 满足时：播放器铺满，`hasSidePanel = fillsWindow && !isPip && sidePanel != null`，右侧可滑出侧栏（`VideoSidePanel`）。侧栏打开入口是顶栏右侧 `menu_open_rounded`（`video_page.dart:447-454`）与底栏「选集面板」按钮（`player_item_panel.dart:715-721`）；侧栏打开时自动定位当前集（`video_page.dart:344`）。

**播放器加载/错误态**（`video_page.dart:355-490`）：
- 解析中：黑底 `LoadingIndicator` + 「视频资源解析中」；解析成功但播放器未就绪：「视频资源解析成功, 播放器加载中」；`isBuffering || videoPageController.loading` 时中心另有菊花（`player_item.dart:1373-1380`）。
- 解析失败：`MediaErrorWidget(title: '暂时无法播放', errMsg: errorMessage)`（`video_page.dart:369-375`）。注意它没传 `onRetry`，**卡片内没有重试按钮**；重试靠覆盖在其上的顶栏刷新按钮（`:437-446`）调用 `changeEpisode(selectedEpisode.episode, currentRoad: selectedEpisode.road)` 重试当前选集。
- 顶栏（非全屏/竖屏）还有：返回、拖动区、刷新、侧栏开关、调试日志开关（`bug_report`，显示 WebView 解析日志）；`playerLoading` 时 `PlayerItem` 整个被卸载（`:472-486`），所以每次切集 PlayerItem 重建、`initState` 重新起 1 秒定时器（`player_item.dart:1290`）。

**PlayerItem 覆盖层**（`player_item.dart:1340-1599`）：视频 Surface → 弹幕 `DanmakuScreen` → 截图反馈 → `PlayerItemPanel` →（非桌面、未锁面板）`PlayerGestureDetector`。
- 面板顶栏（`player_item_panel.dart:802-1020` 左右）：返回、标题 `title [当前集 identifier]`、快进按钮（tooltip「快进80秒，长按修改时间」，长按弹「跳过秒数」对话框 `:303-331`）、桌面截图控件、画中画、紧凑态弹幕开关、「收藏」按钮（`PlayerPanelHoldCollectButton`）、「更多选项」菜单。
- 「更多选项」：紧凑态含 视频比例/倍速/超分辨率/一起看；全态含 弹幕切换、弹幕设置(紧凑)、视频详情、远程投屏、外部播放器等（`player_item_panel.dart:891-940+`）。
- 顶部 HUD：拖拽进度 HUD、倍速 HUD、音量/亮度 HUD（`player_item_panel.dart:463-510`）。
- 底栏 `PlayerTransportBar`（`:724-800`）：播放/暂停、**下一集**（右上角常驻，调用 `handlePreNextEpisode('next')`，越界 toast「已经是最新一集」/「已经是第一集」，`player_item.dart:395-427`）、进度条（含缓冲）、时间 `当前 / 总长`、宽屏控制区（桌面：弹幕输入/设置；移动：弹幕开关+设置+输入、超分辨率文字按钮、倍速菜单、视频比例、选集面板）、全屏按钮（PiP 不显示；移动竖屏 `fillsWindow && !fullscreen` 也不显示）。
- 自动隐藏：`playerControllerLayerDisappearTime` 默认 4000ms（`settings_keys.dart:568-572`）；菜单打开、进度拖动、弹出底部层时通过 `PlayerPanelHold` 阻止隐藏（`player_item.dart:936-972`）。
- 锁面板：`panel.lockPanel` 时双击/长按手势和手势拖动层失效（`player_item.dart:1392-1425,1505`）。

**选集面板**（`episode_selection_panel.dart`）：
- 顶部标题：`title`（播放源返回的标题，空则「剧集列表」）（`:315-328`）。
- 线路：`roads.length > 1` 时显示一张 `SplitListSelectorCard`：副标题「播放线路 · 共 N 条」，点击弹 `EpisodeRoadPickerSheet`「选择播放线路 / 共 N 条线路」，每行 `01` 序号 + 线路名 + `N 集` + 选中勾（`:330-341`、`episode_road_picker.dart:22-52`）。线路名空则回退「线路 N」（`:78-80`）。
- 固定工具栏：定位当前集、列表/网格视图切换、在线时的「缓存剧集」下载按钮（`:356-371`、`:565-666`）。
- 长列表分段：`EpisodeRanges` —— ≤50 集不分段；>50 按 50 一段；>300 按 100 一段；`EpisodeRangeStrip` 横条显示 `1-50` 之类并自动滚到当前段（`episode_range_strip.dart:9-37`）。
- 列表行：两位序号徽标、集标题（`road.identifier[i]`）、下载副标题（如「缓存 42%」，失败标红）；网格瓦片同样带选中态与下载角标（`:475-515`、`:431-473`、`:863-873`）。
- 空态：「这条线路暂无剧集」（`:393-401`）。离线模式隐藏缓存按钮（`:366`）。
- 选中行为：点其它集 → 先收起侧栏再 `changeEpisode(episode, currentRoad: road)`；点当前集忽略（`video_page.dart:524-531`）。
- 面板结构：`PlayerContentTabs` 固定两个标签「选集」「评论」（`player_content_tabs.dart:46-58`），侧栏打开时带关闭按钮。

### 1.4 播放历史记录（record）

**模型（Hive）** —— `history_module.dart`：
```dart
@HiveType(typeId: 1)
class History {
  @HiveField(0) Map<int, Progress> progresses = {}; // 每集一份进度
  @HiveField(1) int lastWatchEpisode;
  @HiveField(2) String adapterName;        // 规则(插件)名
  @HiveField(3) BangumiItem bangumiItem;   // 元数据快照
  @HiveField(4) DateTime lastWatchTime;
  @HiveField(5) String lastSrc;            // 在线：所选用时来源 src
  @HiveField(6, defaultValue: '') String lastWatchEpisodeName;
  @HiveField(7, defaultValue: 'online') String entryKind; // 'online' | 'offline'
  @HiveField(8, defaultValue: '') String episodePageUrl;
  String get key => scopedKey(adapterName, bangumiItem, entryKind);
}
```
- **唯一键**：`legacyKey(adapterName, bangumiItem) = adapterName + bangumiItem.id`；现行 `scopedKey = '${legacyKey}::${entryKind}'`（`:123-135`）。即 **同一规则 + 同一 Bangumi 条目 + online/offline 各一条 History**；不含线路/集。Hive box `histories` 直接用该字符串做 key（`history_repository.dart:280`）；读取时兼容旧 key（`:392-408`），online 写入后会删旧 key（`:281-283`）。
- `Progress`（`history_module.dart:143-176`）：`episode`、`road`（线路下标）、`_progressInMilli`、`updatedAtMs`。
- `PlaybackHistoryIdentity`（`:17-79`）：`canRecord = pluginName.isNotEmpty && episodeNumber > 0`。注意 **online 的集号是线路列表内的 1-based 位置** `listIndex`（`video_controller.dart:845-863` 的 `EpisodeRef.online`：`historyEpisodeNumber: listIndex`；标题里解析的集数另存 `danmakuEpisodeNumber`）。
- 写入位置：`player_item.dart:1131-1141` 在 1 秒定时器里，`playerPlaying && !loading && identity?.canRecord` 时调用 `historyController.updateHistory(identity, playerPosition, duration: playerDuration)`。`PlayerController.init` 与每集切换会重算 identity（`video_controller.dart:292-313,457-458,501`）。
- 写入逻辑（`history_repository.dart:202-299`）：隐私模式直接跳过（`:218-220`）；首次创建填 `adapterName/now/onlineBangumiSrc/episodeTitle/entryKind/episodePageUrl`，之后 `lastWatchEpisode=episode`、`lastWatchTime=now`，非空才覆盖 `lastSrc/lastWatchEpisodeName/episodePageUrl`；`progresses[episode]` 更新 `road/progress/updatedAtMs` 后 `put(history.key, history)`；随后追加同步日志（WebDAV/Sync 服务，`:284-290`）。
- **看完判定**（无独立"已看"字段）：`updateHistory` 开头
  ```dart
  // 距结尾过近视为已看完，归零保存
  if (duration > Duration.zero &&
      progress >= duration - nearEndWatchedThreshold) {
    progress = Duration.zero;
  }
  ```
  （`:207-211`），`nearEndWatchedThreshold = Duration(seconds: 5)`（`constants.dart:183-185`）。因此看完后 `Progress` 仍在但 progress=0，历史卡片不显示「看到…」（`history_record_tile.dart:32-41`）。
- **续播路径**：
  1. 在线进入 `/video/`（`video_page.dart:168-209` `_initOnlineMode`）：`historyController.lastWatching(bangumiItem, currentPlugin.name)`（取 `progresses[lastWatchEpisode]`，`history_repository.dart:302-318`）→ 若 `roadList` 长度/集数合法则 `resetEpisodeState(episode: progress.episode, road: progress.road)`；若 `playResume` 开则 `historyOffset = progress.inSeconds`；然后 `changeEpisode(ep, road, offset: historyOffset)`。
  2. offset 进入解析与播放：`video_controller.dart:606-610` `resolve(url, useLegacyParser, offset)` → `PlaybackInitParams(offset: source.offset)`（`:622-648`）→ `PlayerPlaybackController.createVideoController(offset: …)` → `player.open(Media(videoUrl(), start: Duration(seconds: offset), httpHeaders: …), play: autoPlay)`（`player_playback_controller.dart:469-473`）。
  3. 离线/缓存播放：每集都用历史 offset —— `final resolvedOffset = offset > 0 ? offset : getHistoryOffsetFor(_playbackHistoryIdentity!);`（`video_controller.dart:506-507`），`getHistoryOffsetFor` 读 `playResume` + `findProgress(...)`（`:275-290`）；在线手动切集时不带 offset（`changeEpisode(... currentRoad: ...)` 默认 0，`player_item.dart:1121-1123`、`video_page.dart:524-531`），因此**在线换集不自动续播**，只有离线每集续播。
  4. 历史页点条目恢复：`HistoryPlaybackService.open`（`history_playback_service.dart:40-56`）。offline：在已下载剧集里按 `episodePageUrl` 优先、集号兜底匹配，再查本地文件路径，失败返回 `HistoryPlaybackUnavailable('未找到可用缓存')`（`:98-142`）；online：要求 `lastSrc` 非空、按名字找已装规则、`queryChapterRoads(lastSrc)` 非空，任一失败返回 `'在线源不可用，请重新选择播放源'`（`:58-96`）。成功则 `pushNamed('/video/', arguments: OnlineVideoPlaybackArgs(...))`，随后仍走 `_initOnlineMode` 恢复集/线路/offset（`history_page.dart:184-203`）。
- **隐私模式**：`privateMode` 开时不写历史（`history_repository.dart:218-220`），也不记搜索历史（`search_controller.dart:79-86`）；历史页无入口说明。
- **历史页展示/删除/清空**：见 §3.5。

### 1.5 自动下一集与线路/解析失败行为

**【源码确认】自动下一集**在 `player_item.dart:1114-1169` 的 1 秒定时器里：
```dart
if (playerController.playback.completed && !videoPageController.loading) {
  if (playerController.playback.resumedNearEnd) {
    // Replay stale near-end resumes instead of advancing to the next episode.
    unawaited(playerController.playback.restartFromBeginning());
  } else if (playingSelection.episode < playingRoadData.data.length &&
      autoPlayNext) {
    ...
    KazumiDialog.showToast(message: '正在加载${nextRef.displayTitle}');
    try { playerTimer!.cancel(); } catch (_) {}
    widget.changeEpisode(playingSelection.episode + 1,
        currentRoad: playingSelection.road);
  }
}
```
- 仅在**同一线路**内 +1 集；最后一集无任何动作（无提示）。
- 无倒计时、无"即将播放下一集"浮层、无取消按钮；`autoPlayNext` 在 `initState` 读一次（`:1281`）。
- `resumedNearEnd`：本次从距结尾 5s 内起播（`resumedNearEnd = startOffset > 0 && startOffset(sec) >= duration - 5s`，`player_playback_controller.dart:157-164`）→ 判定为"看完"，触发 `restartFromBeginning()`（seek 0 + play + `startOffset=0`，`:166-184`），而不是切下一集。

**失败行为**（`video_controller.dart`）：
- 切集先 `_beginEpisodeSwitch`（loading=true、errorMessage=null、重置评论/选集，`:382-396`）→ `playerController.stop()` 卸载播放器 → `_resolveOnlineEpisode`；解析不到集 → `_failLoading('集数解析失败')`（`:449-455`）；离线找不到本地文件 → `_failLoading('该集数未下载')`（`:491-499`）。
- 解析服务异常（`:660-672`）：`VideoSourceTimeoutException` → `_failLoading('视频解析超时，请重试')`（WebView 服务默认超时 15s，`webview_video_source_service.dart:29,86-91`）；其它异常 → `_failLoading('视频解析失败：${e.toString()}')`；取消 → 静默（不设错误）。
- `_failLoading` 仅 `_loading=false; _errorMessage=message;`（`:412-416`）。**没有自动重试、没有自动换线路/换源、也没有回退到上一个可用源**。页面此时显示错误组件 + 顶栏刷新图标（重试=用 `selectedEpisode` 再走一遍 `changeEpisode`，注意失败后 `selectedEpisode` 已经是指向失败的那一集，见 `_beginEpisodeSwitch` 先写 `selectedEpisode = selection`）。
- 播放器初始化失败（`playerController.init` 返回 false）：`VideoPageController` 仅 `_playbackSessions.cancel()`（`:536-538,657-659`）；`PlayerController.init` 里 catch 后记日志并把 `playback.loading=false`（`player_controller.dart:220-227`）。**【源码确认】没有专门错误文案/回退分支**；界面实际落到什么状态未运行验证（**【推测】** 会停留在可重试的空画面，由用户手动切集/点刷新恢复）。
- 播放期错误：`player.stream.error`（`player_playback_controller.dart:435-453`）→ `PlayerErrorMapper.toActionableMessage`（`player_error_mapper.dart:5-14`）在错误文本含 `Failed to recognize file format`，或正在缓冲且含 `Failed to open` 时给出「加载失败, 请尝试更换其他视频来源」；否则若设置 `showPlayerError` 开则吐「播放器内部错误 <event> <url>」5 秒。两种都带 SnackBar 动作按钮（`showActionButton: true`，未传 label 时按钮文字是默认的 `Dismiss`，`dialog.dart:111-149`）。**不会自动切下一集或自动换线路。**
- 切集触发的弹幕加载失败：toast「弹幕加载失败，可手动检索」（`video_controller.dart:565,572`）。

### 1.6 WebView 播放与内置播放如何切换

- **【源码确认】当前 main（2.5.0）没有"WebView 播放"模式，也就没有切换开关**：
  - `useWebview`、`useNativePlayer`、`muliSources` 仍是 `Plugin` 字段，但注释写明只是兼容导入导出：`plugins.dart:26-34`
    ```dart
    bool muliSources;
    /// Legacy schema field retained for rule import/export compatibility.
    bool useWebview;
    /// Legacy schema field retained for rule import/export compatibility.
    bool useNativePlayer;
    ```
    `plugin_editor_page.dart:220-228` 注释「Preserve legacy fields that the editor no longer exposes.」；全仓 `gh search code useWebview / useNativePlayer / muliSources` 只命中 `plugins.dart`、`plugin_editor_page.dart`（回写字段，无 UI 开关）、`plugin_http_module.dart`（目录条目 DTO）和测试；`plugins_controller.dart`、`video_*`、`player_*` 没有任何读取。
  - 线上真实规则仓 `KazumiRules` 的 `AGE.json` 等仍带 `"muliSources": true, "useWebview": true, "useNativePlayer": true`，只是被沿用。
  - `README.md:143` 还留着旧 Q&A：「尝试关闭自定义规则的使用内置播放器选项, 这将尝试使用 webview 进行播放」——**与当前 main 代码不一致，属过期文档**。
- **WebView 在当前的唯一角色是解析视频源**：`WebViewVideoSourceService`（`webview_video_source_service.dart:11-120`）持有一个隐藏的 `VideoWebviewController`（按平台选实现：`lib/webview/video/impl/video_webview_{android,apple,windows,linux}_impl.dart` 与 `video_webview_controller.dart`），`loadUrl(episodeUrl, useLegacyParser, offset)` 后等 `onVideoURLParser` 事件（带 url/offset/format），默认 15s 超时，解析完 `unloadPage()` 复用实例；`VideoPageController` 每个路由持有 `_videoSourceService ??= WebViewVideoSourceService()`（`video_controller.dart:596-610`）。规则级 `useLegacyParser`（API Level 3+）决定嗅探方式：iframe src 监听（旧）或 JS hook（新）（`KazumiRules/README.md` 的 Legacy Parser 说明；`video_source_service.dart:78`）。解析日志通过 `onLog` → `logStream` 显示在播放页的调试控制台（`video_controller.dart:149-154,598-603`、`video_page.dart:190-199,248-252`）。
- **历史对照（旧版本）**：tag `1.8.6` 的 `lib/pages/video/video_page.dart`（ref=1.8.6）里 `currentPlugin.useNativePlayer` 决定显示 `PlayerItem` 还是显示全屏 `WebviewItem`（脚本见 `Positioned.fill(child: (!useNativePlayer || loading) ? Container() : PlayerItem(...))` 与 `SizedBox(height: ... ? 0 : null, child: const WebviewItem())`，约在该文件 657-681 行）；规则编辑器有开关「内置播放器 / 使用内置播放器播放视频」（`plugin_editor_page.dart`@1.8.6:153-163）。到 tag `2.0.0` 的 `video_page.dart` 已不再引用 `useNativePlayer`（已用 `grep` 验证无命中）。

---

## 2. 多源搜索

> 先厘清两个"搜索"：**番剧搜索页**（底部/侧栏「推荐/时间表/追番/我的」之外通过搜索图标进入，`/search`）搜的是 **Bangumi 元数据**（`BangumiApi.bangumiSearch`，§4）；**多源搜索**是番剧详情页的「播放来源」底部弹层 `SourceSheet`。当前 main 里用户要先通过 Bangumi 搜索找到条目，才能发起多源搜索。

### 2.1 `muliSources` 是什么语义？搜索时是否同时查多个规则/站点？

- **【源码确认】字段层面**：`Plugin.muliSources`（注意拼写就是 `muli` 不是 `multi`）是规则 JSON 中的 bool，缺省 `true`（`plugins.dart:26,56,86,127,156`）。规则编辑器不再展示它，只在加载时读入、保存时原样写回（`plugin_editor_page.dart:220-228,336,982`）。
- **【源码确认】运行时无读取**：`gh search code "muliSources" --repo Predidit/Kazumi` 仅命中 `lib/plugins/plugins.dart`、`lib/pages/plugin_editor/plugin_editor_page.dart`、`test/plugin_api_config_test.dart`。旧 tag 1.8.6 / 1.0.0 的编辑器与运行时也未见读取（`muliSources` 在 1.0.0 的规则编辑器里就已是只读入不展示）。
- **【推测】语义**：从命名（multiSources 的拼写错误）与早期就存在、始终未接线的轨迹看，原意应是"该规则支持/启用多源搜索"，但**当前实际行为与该字段无关**。
- **【源码确认】真实多源行为**：进入来源弹层时 `_searchService.queryAllSource(_keyword)`（`source_sheet.dart:66`）→ `PluginSearchService.queryAllSource` 先清空旧结果、给每个已装规则置 `PluginSearchStatus.pending`，再 `Future.wait(plugins.map((p) => _queryPlugin(p, keyword)))` 并发查询**所有**已装规则（`plugin_search_service.dart:63-107`）。`_queryPlugin` 用规则实例的 `queryBangumi(keyword, shouldRethrow: true, cancelToken)`（`plugins.dart:234-249`，内部走 `RuleEngine.search`，`rule_engine.dart:36-96`，XPath 或 API 模式由规则 `searchMode` 决定）。所以：**不是单规则多站，而是"一条规则=一个站点/数据源"，对所有已装规则同时查；`muliSources` 不参与**。

### 2.2 入口与检索词

- 入口：番剧详情页右下角 FAB「开始观看」（`info_page.dart:488-493`）→ `_startWatching`（`:318-336`）：若本地没有规则，toast「还没有规则，无法开始观看」并给「添加规则」动作跳 `/settings/plugin/`；否则 `showAdaptiveBottomSheet` 弹 `SourceSheet(infoController)`。
- 检索词：`item.nameCn.isEmpty ? item.name : item.nameCn`（`source_sheet.dart:56-57`）。每个规则可拥有自己的检索词（`_sourceKeywords[pluginName]`，`:47,76,84`），其余规则用默认词。

### 2.3 结果如何展示（是否按规则分组？每条来源标识？）

- **【源码确认】按规则分组**：`build` 先按 `_pluginsController.pluginList` 的顺序为每个插件建 `_SourceSearchGroup(name, keyword, status, results)` 空壳，再把按完成顺序到达的 `pluginSearchResponseList` 结果塞回各自的组；同组内按 `result.src` 去重（`source_sheet.dart:178-203`）。即**组的顺序稳定=规则列表顺序，组内顺序=到达/规则解析顺序**。
- 每组状态来自 `pluginSearchStatus`（`PluginSearchStatus { pending, success, error, noResult, captcha }`，`plugin_search_module.dart:1-2`），显示文案见 `source_sheet_view.dart:23-30`：
  - `pending` →「检索中…」（组头）+ 组内一行「正在检索…」菊花（`:417-431`）
  - `success` → `N 个结果`；结果为空显示「无结果」
  - `noResult` →「无结果」
  - `error` →「检索失败」
  - `captcha` →「需要验证」
- 弹层头：`MaterialBottomSheetHeader(title: '播放来源', description: pending>0 ? '检索中 x/y · N 个结果' : 'y 个来源 · N 个结果')`（`source_sheet_view.dart:134-141`）。
- **折叠/预览/展开**：每组默认折叠；**第一个有结果的组自动进入预览（只显示第 1 条）**（`source_sheet_view.dart:85-90,304`）；结果 > 1 时末尾有「展开全部 N 个结果 / 收起全部条目」行（`:312-348`）；若该组检索词被改过，组内显示「检索词：xxx」（`:251-259`）。
- **每条结果只有 `name` + 播放箭头**，`semanticsLabel` 为 `播放 ${result.name}，来源 ${group.name}`（`:383-415`）；`SearchItem` 只有 `name`、`src` 两个字段（`plugin_search_module.dart:4-16`）。来源标识由**组头（规则名）**承担，不在每行重复。
- 每组右侧「…」菜单（`:353-381`）：修改此来源的检索词 / 使用别名检索此来源 / 重新检索此来源 / 在浏览器中打开。

### 2.4 怎么切换视频源/线路

- **换源**：在 `SourceSheet` 里点另一条结果（或另一组里的结果）。
  - 点结果 → `_openSearchItem`（`source_sheet.dart:121-148`）：阻塞式 loading 对话框「正在获取播放列表」（桌面可点遮罩取消，可取消 `RuleCancelToken`）→ `plugin.queryChapterRoads(searchItem.src)`（`plugins.dart:251-256`）→ 空则抛 `ChapterErrorException`；成功则 `context.pushNamed('/video/', arguments: OnlineVideoPlaybackArgs(bangumiItem: infoController.bangumiItem, plugin, title: searchItem.name, src: searchItem.src, roads: roads))`。
  - 任何失败：`onError` toast「未能获取播放列表，请重试或选择其他结果」，弹层保持打开（`:144-147`）。
  - 注意多源换源发生在**进播放页之前**；进入 `/video/` 后要换源需返回详情页重新选。播放页内只能换**线路**（同一规则返回的 `roads`）。
- **换线路**：见 §1.3 的 `EpisodeRoadPickerSheet`；选中某线路后只是改变面板内 `_visibleRoad` 视图；点该线路下某一集才 `onEpisodeSelected(episode, road)` → `_closeSidePanel()` → `changeEpisode(episode, currentRoad: road)`（`video_page.dart:524-531`）。因此换线路 = 以目标集重新解析（会先 `stop()` 再解析 URL）。`media_kit` 的 `PlaylistMode.none`，没有跨线路预加载。

### 2.5 失败 / 无结果如何处理（是否可见可重试？）

- 状态可见：组头标签（上表）+ 组内状态区（`_buildSourceBody`，`source_sheet_view.dart:270-300`）。
- **成功但 0 条** 或 `noResult`：空态 `GeneralEmptyState(icon: search_off, title: '没有找到匹配结果')`，两个动作：「修改检索词」「使用别名」（`:277-293`）。
- **失败（error）**：`_buildSourceIssue(requiresVerification: false)`：标题「检索失败」，文案「可以重试，或打开网站检查是否可用。」，按钮「重试」「打开网站」（`:433-504`）。重试=`_retry(name)` → `_querySource(_keywordFor(name), name)`（`source_sheet.dart:88`），只重查该组，结果替换该组旧条目（`plugin_search_service.dart:27-36` 先 removeWhere 再查）。
- **需要验证（captcha）**：`requiresVerification: true`：标题「需要验证」，文案「完成网站验证后继续检索。」，按钮「进行验证」。点击走 `_SourceCaptchaFlow.start(plugin, keyword)`（`source_sheet.dart:211-212`，实现 `source_captcha_flow.dart`）：按规则 `antiCrawlerConfig` 的 captchaType 弹 WebView/验证码图片（`正在验证`/`验证通过` 对话框等）；验证成功后把加载到的 HTML 交给 `applyHarvestedSearchResult(pluginName, html)`（`plugin_search_service.dart:40-58`，内部 `rule.parseHarvestedSearch(html)` → `RuleEngine.tryParseHarvestedSearch`，`rule_engine.dart:103-128`；API 模式或 POST 规则直接返回 null 回退）——能解析出结果就直接标 `success` 并把结果加入列表、toast「验证成功」；解析不出则弹「验证通过」后回调 `_retry(plugin.name)` 再正常检索一次（`source_sheet.dart:90-100`）。
- **打开网站**：`_openInBrowser(name)` 用 `launchUrl` 打开规则的 `searchURL.replaceAll('@keyword', 编码后的关键词)`（API 规则打开 `baseUrl`），失败 toast「无法打开浏览器，请稍后重试」（`source_sheet.dart:102-119`）。
- **改检索词/别名**：
  - 修改检索词对话框（`source_alias_dialog.dart` 内 `_showCustomKeywordDialog`，标题「修改检索词」）：提交后若别名列表里没有该词则 `item.alias.add(keyword)` 并 `_collectController.updateLocalCollect(item)` 写入收藏快照（只在已收藏时才会持久化到该处；未收藏时仅内存）/本次会话生效，再只重查该组（`source_sheet.dart:164-175`）。
  - 使用别名：若 `bangumiItem.alias` 空 toast「无可用别名，试试修改检索关键词」；否则弹别名检索对话框（可删除别名——「删除后无法恢复，确认要永久删除这个别名吗？」、可新增），选一个别名即只重查该组（`source_sheet.dart:150-162`）。
- **整层取消**：弹层 dispose 时 `_searchService.cancel()`（`:69-74`）→ `_isCancelled = true` 且 `RuleCancelToken.cancel()`；在途查询回来后 `if (_isCancelled || session.isStale) return;` 丢弃（`plugin_search_service.dart:79-107,124-127`）。
- **错误到状态映射**：`_handleSearchError`（`plugin_search_service.dart:109-122`）：`CaptchaRequiredException`→`captcha`；`NoResultException`→`noResult`；其余（含 `SearchErrorException`）→`error`，按 `error.pluginName` 记状态以防名字不一致。
- **规则引擎侧**：XPath 规则解析出 0 条抛 `NoResultException`（`rule_engine.dart:74-76`）；搜索阶段收到反爬挑战（Cloudflare `cf-mitigated: challenge` 或 `antiCrawlerConfig` 检测到挑战页）转 `CaptchaRequiredException`（`:64-69,216-262`）；请求/解析异常包成 `SearchErrorException`（`:51,61,94`）。API 模式/搜索模式切换在 `RuleExecutionConfig`（`plugins.dart:188-214`）。

### 2.6 番剧搜索页（容易混淆，非多源）

- `SearchPage` 搜索框「搜索番剧名称」，走 `SearchPageController.searchBangumi`（`search_controller.dart:70-132`）：`SearchParser(input)` 解析筛选语法；输入是纯数字 id 时直接 `BangumiApi.getBangumiInfoByID`；否则 `BangumiApi.bangumiSearch(keyword, tags, sort, dateRange, rankRange, scoreRange, weekdays)`，每页 20 条、最多翻 3 页找新结果。只搜 **Bangumi**，不搜任何规则站点。
- 搜索历史：非隐私模式保存，最多 10 条，重复词先去重（`:79-86`）。空结果或失败 `isTimeOut = bangumiList.isEmpty && (pagesFetched == 0 || !hasMoreSearchResults)`，界面显示「没有找到番剧」/重试（`search_page.dart:264,319-330`）。
- 额外过滤：「不显示已看过/已抛弃番剧」（按收藏类型取 id 过滤）、图片搜番（trace.moe，`TraceApi.searchAnimeByImageFile/Url`，`search_controller.dart:153-191`）、单独 `image search page`。

---

## 3. 追番 / 收藏

### 3.1 数据模型与存储（Hive box？字段？唯一键？）

- 存储引擎 `hive_ce`（`pubspec.yaml:28-29`）；Hive 目录 `${appSupport}/hive`，`GStorage.init` 打开以下 box（`storage.dart:149-166`）：`favorites`(旧)、`collectibles`、`histories`、`setting`、`collectchanges`、`shieldList`、`searchHistory`、`downloads`、`bangumiInterests`。box 损坏时删文件重建（`:174-210`）。
- **收藏模型** `collect_module.dart:7-34`：
  ```dart
  @HiveType(typeId: 3)
  class CollectedBangumi {
    @HiveField(0) BangumiItem bangumiItem; // 整份元数据快照（Hive typeId 0）
    @HiveField(1) DateTime time;
    @HiveField(2) int type; // 0 未收藏 1 在看 2 想看 3 搁置 4 看过 5 抛弃
    String get key => bangumiItem.id.toString();
  }
  ```
  **唯一键 = Bangumi 条目的数字 id**；写入用 `collectibles.put(bangumiItem.id, collectible)`（`storage.dart:123-128`、`collect_crud_repository.dart:108-124`），没有"规则维度"（同一个 Bangumi 条目只有一条收藏）。`CollectType` 枚举见 `collect_type.dart:4-41`（`none(0) watching(1) planToWatch(2) onHold(3) watched(4) abandoned(5)`，带中文 label）。`time` 每次 add/改状态都会重置为 `DateTime.now()`（`collect_crud_repository.dart:110-115`）→ 实际语义是「最近变更时间」。
- 另有旧 box `favorites`（`Box<BangumiItem>`），仅用于迁移：首次升级时 `CollectController.migrateCollect` 把旧收藏逐条转成 `type=1` 的 collectible 并清空 `favorites`（`collect_controller.dart:265-286`、`storage.dart:22-23` 注释“Don't use favorites box”）。

### 3.2 写入、同步与变更日志

- `CollectController.addCollect(bangumiItem, {type=1})`（`collect_controller.dart:54-78`）：
  - `type == 0` → 转 `deleteCollect`；
  - 若开启 Bangumi 同步（`bangumiSyncEnable`）先 `BangumiSyncService().syncCollectibleWhenIdle(id, type)`；**失败则整次本地修改取消**并 toast「同步到 Bangumi 失败，已取消本次状态修改」（`:163-202`）；
  - 成功（或未开同步）→ `addCollectible(bangumiItem, type)` → `GStorage.appendCollectChange(bangumiId, action: 1 新增/2 更新, type)`（自增变更日志写 `collectchanges` box，`storage.dart:55-106`）→ `loadCollectibles()` 刷新内存列表（`collectibles` 是 MobX observable）。
- `deleteCollect`（`:81-104`）：无 Bangumi 同步 → 仅本地删 + 记 action 3/type 5；有同步 → 弹窗「Bangumi 不支持删除收藏」，三选：取消 / 打开网页（本地删 + `launchUrl('https://bangumi.tv/subject/$id')`）/ 标记为抛弃（转 `addCollect(type=5)`）。
- `updateLocalCollect(bangumiItem)`：只替换已存在 collectible 的 `bangumiItem` 快照并刷新（`collect_controller.dart:204-207`、`collect_crud_repository.dart:127-146`）；调用方仅 `info_controller.dart:168`（详情页从 Bangumi 刷新后）和 `source_sheet.dart:159,171`（改别名时）。
- 同步：WebDAV（`webDavEnableCollect`）与 Bangumi 账号（`bangumiSyncEnable`），入口是追番页右上「同步」（`collect_page.dart:54-102`）→ `CollectSyncDialog` 选择目的地，按 `CollectSyncPlan`（webDav/bangumi 开关 + `BangumiSyncPriority`）执行；手写实现细节不在本票重点。WebDAV 恢复收藏直接写 `collectibles.put`（`storage.dart:263-270`）。
- 收藏按钮 `CollectButton` 与历史条目里的收藏菜单都走 `CollectController`（`info_page.dart:384-388`、`history_page.dart:205-216`）。

### 3.3 追番列表页如何展示与更新

- 入口：底部/侧栏导航「追番」（`menu.dart:157,205`）→ `CollectPage`（标题「追番」，右上「同步」）。`initState` 只 `loadCollectibles()`（`collect_page.dart:59-60`），无下拉刷新、无轮询（在 `collect_library_view.dart` 中未找到 `RefreshIndicator`）。
- 视图 `CollectLibraryView`（`collect_library_view.dart`）：
  - 分类 Tab：`[全部(null), 在看, 想看, 看过, 搁置, 抛弃]`（`:15-22`，注意顺序与枚举不同：看过在搁置前），默认选「在看」（`:68`）。每 tab 显示数量（`collect_library_query.dart:32-34`）。
  - 排序 `CollectSort { 最近变更, 番剧名称, 平均分最高, 开播时间 }`，默认「最近变更」（`collect_library_query.dart:4-12,36-57`；`collect_library_view.dart:62`）。
  - 搜索：工具栏放大镜展开搜索框（tooltip「搜索收藏」），按 `nameCn/name/alias` 多关键词 AND 匹配（`collect_library_query.dart:20-30`）。
  - 布局：`CollectLayout`（网格/列表，持久化 `defaultCollectLayout`），`CollectPage` 读一次并可切换（`collect_page.dart:52-60`）。
  - 卡片（`collect_library_card.dart`）：封面、标题、年份（来自 `airDate`）、评分标签（`collectRatingLabel`：有个人评分显示「我的评分 N 分」，否则 `ratingScore > 0` 显示「平均分 X.X 分」，`collect_rating.dart:3-11`，受 `showRating` 设置控制）、状态徽标；操作可改收藏状态（在看/想看/搁置/看过/抛弃）或「取消收藏」（`:419-464`）。点开进 `/info/`。
  - 空态文案按 Tab 区分：「还没有在追的番剧」「还没有想看的番剧」「还没有看过的番剧」「没有搁置的番剧」「没有弃追的番剧」，搜索无结果时「还没有收藏的番剧」+ `search_off` 图标（`:493-512`）。
- **"更新"指的是什么**：没有追番更新检测/提醒，也没有刷新按钮。列表里的 `bangumiItem` 快照只在：①进详情页时若触发了 Bangumi 刷新则 `updateLocalCollect` 回写；②改别名/检索关键词时；③Bangumi/WebDAV 同步时 才变化。列表本身不主动拉新元数据。

### 3.4 更新提醒逻辑

- **【未找到】**：`README.md:68` 功能清单里 `- [ ] 番剧更新提醒` 未勾选；`gh search code "提醒" --repo Predidit/Kazumi` 仅命中该 README 行；无通知渠道（无 local notification/flutter_local_notifications 依赖），无"新集/新话"字段或检查任务。**【推测】** 该功能尚未实现（不是隐藏开关）。

### 3.5 历史记录页如何展示 / 删除 / 清空

- 入口：我的页「历史记录」（`my_page.dart:53-64` → `/settings/history/`；`my_space_view.dart:85,177`）。`HistoryPage`（`history_page.dart`）：
  - 标题「历史记录」；内容非空时右上「管理历史记录」编辑图标 → 进入编辑态显示「完成」与「清空全部历史记录」删库图标（`:110-135`）；编辑态下系统返回先退出编辑（`PopScope`，`:96-102`）。
  - 列表 `HistoryListView`：**按本地自然日分组**，组头「今天」「昨天」「M月D日」或跨年「YYYY年M月D日」+「N 条」（`history_list_query.dart:21-35`；`history_list_view.dart:199-220`）；支持按来源筛选 全部/在线/缓存 与关键词搜索（name/nameCn/alias/规则名），但它是列表内组件（`HistorySourceFilter`，`history_list_query.dart:3-19,37-62`）。
  - 记录卡片 `HistoryRecordTile`（`history_record_tile.dart`）：封面（`images['large']`，无则占位图标）、标题（`nameCn` 优先）、集名（`lastWatchEpisodeName`，空则「第 N 话」）、进度「看到 m:ss」（progress>0 时）、底行「在线|缓存 · 规则名 · HH:mm」（`TimeOfDay.format`）、右侧动作：继续播放 / 编辑态删除 / 更多菜单。语义标签把这些字段拼成一句（`:86-97`）。
  - 删除：编辑态点「删除记录」按钮，或**向左滑动卡片**（`Dismissible endToStart`，确认回调里执行删除后返回 false 由父级移除，失败保留可重试）（`:62-78,178-190`）。`HistoryController.deleteHistory` → 仓库删主 key + 旧 legacy key + 追加同步删除日志，再 `init()` 重拉（`history_repository.dart:341-360`、`history_controller.dart:63-66`）。删除失败 toast「删除失败，请稍后重试」（`history_page.dart:45-48`）。
  - 清空：确认弹窗「清空历史记录？」正文「将删除全部 N 条观看记录，包括在线和缓存记录。此操作无法撤销。」按钮「取消 / 清空全部」→ `clearAll()` → `histories.clear()` + 同步 `appendClearAll()`（`history_page.dart:54-90`、`history_repository.dart:363-376`）。
  - 「继续播放」：见 §1.4 的 `HistoryPlaybackService`，失败 toast 具体原因；外层错误文案「暂时无法继续播放，请稍后重试」（`history_page.dart:184-203`）。
  - 更多菜单（`:230-268`）：番剧详情、收藏状态子菜单（遍历 `CollectType.values`，当前状态 label 显示在菜单上）、删除记录；编辑态右侧变成单个「删除记录」按钮（`_actions`，`:197-228`）。
  - 「我的」页还显示观看统计：`WatchStats.from(histories, downloadRecords)` —— 去重后的已看集数、有进度记录的番剧数、下载任务数（`watch_stats.dart:19-49`）。

---

## 4. 番剧元数据（Bangumi API 等）与兜底

### 4.1 来源与端点

- **【源码确认】全部元数据来自 Bangumi 开放 API**，客户端 `BangumiClient`（`bangumi_client.dart`）统一经 `DioFactory.bangumiDio` 发出：
  - 公共 host：`api.bgm.tv`（`api_endpoints.dart:48`）、`next.bgm.tv`（`:83`）；镜像 `api.kazumi.fyi`（`:35`）；可选走 ECH 或"加速/mirror"路由（`bangumi_client.dart:89-95`；需要鉴权的请求只走官方 ECH 并带 `Authorization: Bearer`，`:97-127`）。镜像的搜索/评论受保护路径会加 `X-AppId/X-Timestamp/X-Signature` 签名头（`:113-125`）。
  - 实际调用（`bangumi_api.dart`）：
    - 搜索：`POST {api.bgm.tv}/v0/search/subjects?limit={0}&offset={1}`（`bangumiRankSearch`，`api_endpoints.dart:60`；实现 `bangumi_api.dart:309-359`，`buildBangumiSearchParams` 固定 `type:[2]`、`nsfw:false`、可选 tag/rank/rating/air_date/air_weekday 过滤，默认 `sort: heat`）。**只保留 `nameCn != ''` 的条目**（`:342-344`）。
    - 时间表：`GET {next.bgm.tv}/p1/calendar`（`bangumi_api.dart:35-55`，`api_endpoints.dart:88`）；备选 `getCalendarBySearch` 用搜索接口按 weekday 归组（`:60-106`）；镜像 `GET api.kazumi.fyi/kazumi/v1/calendar/season`（`:119-146`）。
    - 趋势/热门：`next.bgm.tv/p1/trending/subjects`（`:194-216`）；镜像热门（`:234-259`）。
    - 详情：`GET {next.bgm.tv}/p1/subjects/{0}`（`bangumi_api.dart:361-375`，`api_endpoints.dart:102`）；失败返回 `null`（只记日志）。
    - 其它：关联 `/v0/subjects/{id}/subjects`、角色、staff、剧集、评论、收藏同步等（路径常量见 `api_endpoints.dart:48-102` 及以下，调用见 `bangumi_api.dart:377-769`）。
  - 模型 `BangumiItem`（Hive typeId 0，`bangumi_item.dart`）：`id, type, name, nameCn, summary, airDate, airWeekday, rank, images(Map<String,String>), tags, alias, ratingScore, votes, votesCount, info` + 非持久 `metaTags/interest`。`fromJson` 兼容 `api.bgm.tv`（`infobox[].value`、`rating.count` 为 Map）和 `next.bgm.tv /p1`（`infobox[].values`、`rating.count` 为 List）两种形态；`nameCn` 空时回退 `nameCN` 再到 `name`；`images` 缺失时用 `{"large": json['image'], ...}`；`alias` 取 infobox 里 `key == '别名'` 的 values（`bangumi_item.dart:52-170`）。
- **应用内没有其它元数据源**（无 TMDB/AniList 等）。**但多源播放页的标题/集名不是 Bangumi 的**：`OnlineVideoPlaybackArgs.title = searchItem.name`（规则站点返回的标题，`source_sheet.dart:139`），播放页顶栏/选集标题用这个 `title`（`video_controller.dart:132,163`），选集名来自规则的 `chapterRoads` 解析（`Road.identifier`）；而封面、番剧名、`bangumiItem` 是 Bangumi 快照。

### 4.2 番剧名/封面来自哪里

- 显示名统一规则：`nameCn` 非空用 `nameCn`，否则 `name`（信息页标题 `info_page.dart:364-367`；收藏查询 `collect_library_query.dart:59-62`；历史卡片 `history_record_tile.dart:47-49`；播放器标题 `player_item.dart:642-644`；封面 `bangumiItem.images['large']`，`video_controller.dart:644` 作为 `coverUrl` 传入播放参数、`info_page.dart:419-421` 作背景、`history_record_tile.dart:59` 作缩略图）。缺失时：封面 `images['large'] ?? ''` → 历史卡片用占位 `Icons.movie_outlined`（`history_record_tile.dart:155-166`）；详情页背景为空直接不画（`info_page.dart:513-515`）；封面保存功能无图时 toast「暂无封面」（`info_actions_menu.dart:64-67`）。

### 4.3 没有元数据 / 元数据请求失败时如何处理

- **【源码确认】详情页只做"增量补全"，失败不阻塞**：
  - 打开详情页时先把路由传入的 `inputBangumiItem` 直接赋给 `infoController.bangumiItem`（`info_page.dart:217`），页面立即可渲染标题/封面/评分/简介（可能来自搜索结果、收藏快照或历史快照——它们都是完整 `BangumiItem`）。
  - 仅当 `_needsBangumiInfoRefresh`（`summary` 为空，或票数/评分分布缺失：`votes <= 0 || votesCount.length < 10`）才显示骨架并调用 `_loadBangumiInfo` → `queryBangumiInfoByID(id, type: 'attach')`，至少展示 600ms 骨架（`info_page.dart:54-55,75-80,295-316`）。
  - `InfoController._updateBangumiInfoByID`（`info_controller.dart:148-169`）：
    ```dart
    final value = await BangumiApi.getBangumiInfoByID(id, personal: personal);
    if (value == null) return;                 // 请求失败：保留路由传入的快照
    if (type == "init") { bangumiItem = value; }
    else { // attach/update 只覆盖这些字段，不替换图片/名字/id
      bangumiItem.summary = value.summary; tags = ...; rank = ...; airDate = ...;
      airWeekday = ...; alias = ...; ratingScore = ...; votes = ...; votesCount = ...;
    }
    ```
    注释「Attach metadata without replacing rendered image URLs.」（`info_page.dart:298`）。`getBangumiInfoByID` 内部已 catch 并返回 null（`bangumi_api.dart:361-375`），所以失败只留日志，页面显示已有数据；其它区块（吐槽/角色/关联/制作人员）各自独立请求、各自空态/超时态（`info_page.dart:82-166`）。
  - 剧集评论弹窗用 `BangumiApi.getBangumiEpisodeByID` + `getBangumiCommentsByEpisodeID`（`video_controller.dart:681-720`），失败按会话处理，不影响播放。
- **【源码确认】"完全没有 Bangumi 元数据"的独立播放入口在当前 main 未找到**：所有能进 `/video/` 的路径——①详情页「开始观看」→ `OnlineVideoPlaybackArgs(bangumiItem: infoController.bangumiItem)`；②历史条目 → `HistoryPlaybackService`（`history.bangumiItem`）；③离线下载 → `OfflineVideoPlaybackArgs`；④`/video/` 路由参数不是 `VideoPlaybackArgs` 时直接显示 `RouteErrorPage('播放参数无效，请返回后重试。')`（`video_module.dart:20-26`）。而进入详情页的入口（搜索结果、时间表、热门/推荐、收藏、历史、关联番剧）拿到的都是 Bangumi 条目；搜索页对无中文名的条目直接丢弃（`bangumi_api.dart:342-344`）。也没有手填番剧名/自定义条目的 UI。结论：**当前版本里"元数据"与"能否选源播放"强绑定于 Bangumi 条目；Kazumi 没有为"无 Bangumi 条目"的场景准备兜底模型**（`BangumiItem.fromJson` 的字段缺省空串/空 Map 只是解析容错，不是业务兜底）。**【推测】** 这是 Kazumi 的架构约束，FreeTV 若需要"不依赖 Bangumi 也能搜索→播放"，需自行设计无元数据条目（占位标题/封面、`bangumiId` 用内部 id 或规则+src 作标识）。

---

## 5. 对三张决策票的要点提示（仅基于以上事实）

- **播放器内核与交互规格**：可借鉴——①手势分层（单击/双击按"是否触屏"区分语义、横拖进度带边缘取消、左右半屏竖拖、长按倍速）；②面板「顶部标题+快进+收藏+更多；底部播放/下一集/进度/时间/弹幕/超分/倍速/比例/选集/全屏」；③选集面板的"线路选择卡 + 分段条 + 网格/列表 + 缓存状态"信息层级；④多档超分与低内存缓存策略显式化。需谨慎——①Kazumi 的倍速"记忆"只是全局默认值，若 FreeTV 要"按番剧记忆"需另建模型；②其"看完判定"是单一 5 秒阈值且无独立已看标记；③错误态只有刷新一个恢复入口。
- **搜索与多源结果规格**：可借鉴——按规则分组、每组独立状态机（pending/success/noResult/error/captcha）、首结果组自动预览、每组独立检索词/别名/重试/浏览器打开、别名与自定义词回写条目。注意——Kazumi "番剧搜索"（元数据）与"播放来源搜索"（多源）是两段式；`muliSources` 已名存实亡。
- **追番与播放记录模型**：可借鉴——History 以「规则×条目×在线/离线」为唯一键、集→进度 Map、5 秒看完归零、续播带 offset 只用于进入时/离线；收藏以条目 id 为键、整份元数据快照 + 状态枚举 + 变更时间 + 独立变更日志（action/type/时间戳）支撑同步；历史页按日分组 + 在线/离线筛选 + 左滑删 + 二次确认清空 + 继续播放前先重新解析来源。Kazumi 没有每集"已看/未看"字段、没有更新提醒、收藏元数据不自动刷新——FreeTV 若要这些是新增能力。

---

## 6. 明确"未找到 / 无法确认"的点

1. **自动跳过片头片尾**：全仓搜「片头」无结果；只有固定 80s 快进按钮。**未找到**。
2. **追番更新提醒 / 新集检测 / 通知**：全仓搜「提醒」只命中 README 未勾选条目；无通知相关依赖。**未找到（未实现）**。
3. **按番剧/集记忆倍速**：无对应存储键与读取逻辑。**未找到**。
4. **当前 main 的 WebView 播放切换**：代码中无 `useNativePlayer`/`useWebview` 运行时读取；旧版（1.8.6）行为已给出对照。**未找到（已移除）**。
5. **`muliSources` 的原始产品语义**：无代码读取、无提交说明、官方规则文档页未列该字段；"多源开关"为**推测**。
6. **播放器初始化失败（非解析失败）时的页面表现**：源码只看到 `init` 返回 false 后 cancel session、无专门错误 UI；实际界面未运行验证（**推测**）。
7. 未覆盖但不影响上述结论：SyncPlay 一起看协议细节、弹幕源与屏蔽词、WebDAV/Bangumi 同步合并算法（`history_sync.dart`、`bangumi_sync_service.dart`、`webdav.dart`）、下载模块、规则编辑器表单、图片/ECH 加速细节。

## 7. 证据文件索引（仓库相对路径 → 关键内容）

| 文件 | 行号 | 内容 |
|---|---|---|
| `pubspec.yaml` | 4, 28-29, 58, 95-104 | 版本 2.5.0+20500；hive_ce；canvas_danmaku；media_kit(Predidit fork) ref |
| `README.md` | 68, 143, 208-210 | 更新提醒未实现；过期"内置播放器/webview"说明；致谢 media-kit/avbuild |
| `lib/pages/player/controller/player_playback_controller.dart` | 157-184, 249-274, 276-492, 494-548, 640-662 | 近结尾判定；Android 预读挂起；Player/VideoController 创建、mpv 属性、错误流、open(start:offset)；超分；stop/截图 |
| `lib/pages/player/controller/player_super_resolution.dart` | 3-72 | 超分模式/着色器枚举与默认 |
| `lib/pages/player/controller/player_aspect_ratio.dart` | 3-44 | 比例模式 |
| `lib/pages/player/player_controller.dart` | 97-166, 175-297, 350-384 | 音量/静音；init（套用默认倍速、offset、音量和后台）；pause/play |
| `lib/pages/player/player_item.dart` | 395-427, 571-575, 1114-1169, 1290, 1381-1590 | 上下集提示；快进；1s 定时器（历史、自动下一集）；定时器启动；手势/长按 |
| `lib/pages/player/player_item_panel.dart` | 303-331, 415-430, 681-781, 802-940 | 快进时长；宽/窄控制区；顶栏与更多菜单 |
| `lib/pages/player/player_pointer_interaction.dart` | 1-21 | 单击/双击语义 |
| `lib/pages/player/player_gesture_detector.dart` | 39-71 | 横拖进度、边缘取消 |
| `lib/services/player/player_error_mapper.dart` | 1-15 | 播放错误→可操作文案 |
| `lib/services/player/playback_cache_policy.dart` / `low_memory_mode.dart` | 20-21, 3-35 | 缓冲大小与低内存策略 |
| `lib/services/platform/display_mode_service.dart` | 17-33 | 全屏方向/桌面全屏 |
| `lib/pages/video/video_fullscreen_controller.dart` | 6-94 | 全屏 LocalHistoryEntry |
| `lib/utils/constants.dart` | 168-185 | 倍速档位、nearEndWatchedThreshold=5s |
| `lib/pages/video/video_page.dart` | 36-99, 168-209, 311-490, 492-582 | 初始化续播、布局、错误/加载态与刷新、选集面板接线、内容标签 |
| `lib/pages/video/video_page_layout.dart` | 5-60 | 竖屏/宽屏两态布局 |
| `lib/pages/video/video_controller.dart` | 275-290, 382-474, 476-539, 589-673, 819-888 | 续播 offset；切集与失败；离线切集；解析与错误；EpisodeRef（历史集号=listIndex） |
| `lib/pages/video/episode_selection_panel.dart` | 15-22, 78-80, 330-401, 431-515, 565-666 | 选集面板、线路卡、分段、空态、列表/网格、工具栏 |
| `lib/pages/video/episode_road_picker.dart` | 22-52 | 线路选择弹层 |
| `lib/pages/video/episode_range_strip.dart` | 9-37 | 50/100 分段规则 |
| `lib/pages/video/video_playback_args.dart` | 8-49 | 路由参数（Online/Offline） |
| `lib/pages/video/video_module.dart` | 12-34 | `/video/` 路由与参数校验 |
| `lib/modules/history/history_module.dart` | 6-176 | HistoryEntryKind、PlaybackHistoryIdentity、History、Progress、key/legacyKey/scopedKey |
| `lib/repositories/history_repository.dart` | 151-408 | getAll 去重、updateHistory、看完归零、隐私模式、删除/清空、查找兼容 legacy key |
| `lib/pages/history/history_controller.dart` | 18-71 | 历史 MobX 控制器 |
| `lib/pages/history/history_page.dart` | 37-238 | 管理态、删除、清空确认、继续播放/收藏 |
| `lib/pages/history/history_record_tile.dart` | 32-191, 197-268 | 卡片展示、进度文本、左滑删除、动作与菜单 |
| `lib/pages/history/history_list_query.dart` / `history_list_view.dart` | 3-62 / 63-230 | 日分组、来源筛选、搜索、空态 |
| `lib/services/player/history_playback_service.dart` | 40-142 | 历史恢复（在线重查线路/离线找缓存） |
| `lib/pages/settings/player_settings.dart` | 326-353, 453-475 | 自动跳转、自动连播、默认倍速、长按倍速 UI |
| `lib/services/storage/settings_keys.dart` | 51-98, 234-248, 406-418, 456-459, 548-572 | 各默认值（autoPlay/autoPlayNext/playResume/倍速/跳过/超分/亮度手势/隐藏延时等） |
| `lib/pages/player/controller/player_models.dart` | 3-43 | PlaybackInitParams（offset 等） |
| `lib/plugins/plugins.dart` | 22-49, 80-118, 150-181, 234-256 | Plugin 字段（含 legacy）、fromJson/toJson、queryBangumi/queryChapterRoads |
| `lib/plugins/plugins_controller.dart` | 99-118, 133-144 | 规则存储于 `plugins/v2/plugins.json`（非 Hive） |
| `lib/pages/plugin_editor/plugin_editor_page.dart` | 220-228, 333-336, 980-990 | legacy 字段仅保留不回显 |
| `lib/services/plugin/plugin_search_service.dart` | 27-122 | querySource/queryAllSource/错误映射/收验证页结果 |
| `lib/modules/search/plugin_search_module.dart` | 1-34 | PluginSearchStatus/SearchItem/PluginSearchResponse |
| `lib/pages/info/source_sheet.dart` | 44-219 | SourceSheet：检索词、跳播放、浏览器、别名/自定义词、分组构建 |
| `lib/pages/info/source_sheet_view.dart` | 20-504 | 状态文案、自动展开、结果行、展开/收起、错误/验证/无结果 UI、组菜单 |
| `lib/pages/info/source_captcha_flow.dart` / `source_alias_dialog.dart` | 全文 | 验证码 WebView 流程；检索词/别名对话框 |
| `lib/services/plugin/rule_engine.dart` | 36-128, 216-262 | 规则搜索/章节、NoResult/Captcha、harvest 页解析 |
| `lib/services/video_source/webview_video_source_service.dart` | 11-142 | WebView 解析服务（15s 超时、unload 复用） |
| `lib/services/video_source/video_source_service.dart` | 6-93 | VideoSource/异常/接口（useLegacyParser 说明） |
| `lib/pages/search/search_controller.dart` | 70-132 | Bangumi 番剧搜索、搜索历史 |
| `lib/modules/collect/collect_module.dart` / `collect_type.dart` | 7-34 / 4-41 | 收藏模型、key、类型枚举 |
| `lib/repositories/collect_repository.dart` / `collect_crud_repository.dart` | 60-205 / 60-202 | 收藏读取、CRUD、favorites 迁移 |
| `lib/pages/collect/collect_controller.dart` | 44-114, 163-207, 265-306 | 收藏增删、Bangumi 同步门禁、本地快照更新、旧收藏迁移、同步 |
| `lib/pages/collect/collect_page.dart` / `collect_library_view.dart` / `collect_library_query.dart` / `collect_library_card.dart` | 全文 | 追番页（标题、同步、Tab、排序、搜索、布局、卡片操作、空态） |
| `lib/modules/collect/collect_rating.dart` | 3-11 | 评分标签（个人评分优先，否则平均分） |
| `lib/services/storage/storage.dart` | 22-30, 55-128, 149-210 | Hive box 列表、collectchanges id 生成与写入队列、init 打开 box |
| `lib/request/config/api_endpoints.dart` | 35, 48, 60, 83, 88, 102 | Bangumi 域名/路径常量 |
| `lib/request/clients/bangumi_client.dart` | 49-139 | 路由（direct/mirror/ech）、鉴权头、镜像签名 |
| `lib/request/apis/bangumi_api.dart` | 35-375 | 时间表/搜索/详情/趋势及镜像端点、搜索参数与 nameCn 过滤 |
| `lib/modules/bangumi/bangumi_item.dart` | 10-170 | BangumiItem 字段与 fromJson 双形态兼容 |
| `lib/pages/info/info_page.dart` | 47-80, 214-345, 459-494 | 详情页 tabs、刷新条件、FAB 开始观看、加载 |
| `lib/pages/info/info_controller.dart` | 120-169 | Bangumi 详情抓取与 attach 覆盖字段 |
| `lib/modules/my/watch_stats.dart` | 19-49 | 观看统计口径 |
| 历史版本：tag `1.8.6` `lib/pages/video/video_page.dart`、`lib/pages/plugin_editor/plugin_editor_page.dart` | 657-681 左右 / 153-163 | 旧版 `useNativePlayer` 切换 Webview 播放与「内置播放器」开关 |
| 历史版本：tag `1.0.0` 同名编辑器 | 30-32, 67-76, 132-134 | `muliSources` 自最早版本起只存取未使用 |
