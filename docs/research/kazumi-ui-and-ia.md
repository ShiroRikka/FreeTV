# Kazumi 视觉设计与信息架构调研

> 调研对象：`Predidit/Kazumi`（Flutter，Material 3），证据基线为 `main` 提交 `67a846c2742ecf4c72048e70026e05b85e44aa3d`（2026-12-18），`pubspec.yaml` 版本 `2.5.0+20500`。
> 方法：只读 `gh api` 读取源码与 `static/screenshot/*.png`；下文 `路径:行号` 均对应上述提交，截图用 GitHub 永久链接。
> 用途：为 FreeTV「Takanashi 视觉与导航原型」提供设计依据。

## 0. 结论先行（TL;DR）

1. **整体气质**：标准 Material 3（`useMaterial3: true`）+ 大量 Material 3 Expressive 元素（弹簧动效、ConnectedButtonGroup、不规则圆角卡片、MaterialShapes 装饰徽章）。没有自定义 Design Token 文件，色值全部来自 `ColorScheme.fromSeed`（`colorSchemeSeed`），只有「种子色」是硬编码的。
2. **配色机制**：9 套预设种子色（默认 `Colors.green`，另有青/蓝/靛蓝/紫罗兰 `#6750a4`/粉/黄/橙/深橙）+ Android 12/桌面「动态配色」（`dynamic_color` 包）+ 深/浅/跟随系统 + 「OLED 优化」纯黑深色变体。
3. **字体**：内嵌 **Mi Sans**（`assets/fonts/MiSans-Regular.ttf`，family `MI_Sans_Regular`），默认启用，可在外观设置切回系统字体；字号层级完全走 Material 3 `textTheme`（`headlineMedium/headlineSmall/titleMedium/bodyMedium/bodySmall/labelLarge/labelSmall`），仅少数地方覆写字号（28→20、16、13、12）。
4. **形状语言**：小圆角 8/10/12/16，大圆角 20/24/28/32/48，胶囊（`StadiumBorder`）用于评分角标与按钮；卡片 **elevation 0**，靠 `surfaceContainerLow / surfaceContainer / surfaceContainerHigh / primaryContainer / secondaryContainer` 等色调面区分层级，几乎不用阴影。
5. **导航**：4 个主 Tab —— **推荐（/popular）、时间表（/timeline）、追番（/collect）、我的（/my）**。竖屏用 `NavigationBar`（底部），横屏用 `NavigationRail`（左侧，顶部带搜索 FAB），由 `OrientationBuilder` 自动切换。
6. **关键页面**：首页=单列 `CustomScrollView`（吸顶标题下拉切标签 + 3/5/6 列封面网格）；时间表=7 天 `TabBar` + 季度选择 + 1–3 列横向信息卡；追番=分类胶囊 Tab + 搜索/排序/网格↔列表切换；我的=统计面板 + 大号 Expressive 入口瓦片；规则管理=引导卡 + 搜索 + FilterChip + 可拖拽排序的规则卡；规则编辑=4 段分段控件（基本/搜索/选集/高级）+ 分区卡片 + 底部「测试规则/保存」栏。
7. **播放器**：黑底，上下 `black45→transparent` 渐变遮罩 + 白色图标；竖屏 16:9 播放器在上、`选集/评论` 在下；横屏/全屏时播放器铺满、右侧滑出 320–420 宽的圆角侧栏。
8. **截图与当前代码有版本漂移**：README 的 `img_1`（首页为横向标签 Chip 行）、`img_5`（规则卡为带阴影旧样式）、`img_6`（规则编辑器为单页英文长表单）明显早于 2.5.0 代码；做原型应以源码为准，截图仅作气质参考（详见 §5）。

---

## 1. 页面地图与导航

### 1.1 路由总表（flutter_modular）

根模块 `lib/pages/index_module.dart:70-124`：

| 路由 | 页面 | 证据 |
|---|---|---|
| `/` | `InitPage` 启动初始化（无转场） | `index_module.dart:73-84` |
| `/onboarding` | 首次启动引导（免责声明/镜像/规则/更新源） | `index_module.dart:85-92` |
| `/tab/...` | 主壳 `tabModule`（`/tab/popular`、`/tab/timeline`、`/tab/collect`、`/tab/my`） | `index_module.dart:41-68` |
| `/video/` | 播放宿主页 `VideoPage` | `lib/pages/video/video_module.dart:10-33` |
| `/info/` | 番剧详情 `InfoPage` | `lib/pages/info/info_module.dart:8-27` |
| `/search/`、`/search/image`、`/search/:tag` | 聚合搜索、以图搜番、标签直达 | `lib/pages/search/search_module.dart:11-40` |
| `/settings/...` | 设置壳 + 全部子页 | `lib/pages/settings/settings_module.dart:29-104` |
| `/settings/plugin/`、`/shop`、`/editor`、`/test` | 规则管理、规则仓库、规则编辑器、规则测试 | `lib/pages/plugin_editor/plugin_module.dart:10-49` |
| `/settings/history/`、`/settings/download/` | 历史记录、离线下载 | `settings_module.dart:102-103` |
| `/error` | 初始化失败 | `index_module.dart:93-102` |
| `ImageViewer.routePath` | 图片预览（220ms 淡入） | `index_module.dart:34-39,105-119` |

主 Tab 路由表在 `lib/pages/router.dart:25-30`（`/popular`、`/timeline`、`/collect`、`/my`），Tab 切换用 70ms `FadeTransition`（`index_module.dart:27-32`）；Tab 控制器为单例，切换保留状态（`index_module.dart:45-47`）。

### 1.2 主导航壳 `ScaffoldMenu`（`lib/pages/menu/menu.dart`）

- **方向自适应**：`OrientationBuilder` —— 竖屏 `_bottomMenu`（`menu.dart:139-169`），横屏 `_sideMenu`（`menu.dart:171-221`，`menu.dart:110-115`）。
- **底部 `NavigationBar`** 四个目的地，选中态为实心图标、未选中为描边图标（`menu.dart:142-167`）：
  - 推荐 `Icons.home` / `Icons.home_outlined`
  - 时间表 `Icons.timeline` / `Icons.timeline_outlined`
  - 追番 `Icons.favorite` / `Icons.favorite_outlined`
  - 我的 `Icons.settings` / `Icons.settings`
- **横屏 `NavigationRail`**（`menu.dart:176-220`）：背景 `surfaceContainer`；`groupAlignment: 1`（垂直居中）；`labelType: selected`；`leading` 是一个 `elevation: 0` 的 `FloatingActionButton`（`Icons.search`）跳 `/search/`（`menu.dart:184-189`）；内容区右侧 outlet 用 `ClipRRect` 切出 `topLeft/bottomLeft = 16` 的圆角，底下衬 `primaryContainer` 色（`menu.dart:121-137, 172-175`）。
- **返回键**：非首页先回第 0 个 Tab，首页再按一次退出（2 秒内双击，Toast「再按一次退出应用」）（`menu.dart:75-97`）。
- **横屏时首页右上角不再显示搜索按钮**（搜索入口移到侧栏 FAB）：`lib/pages/popular/popular_page.dart:241-246`。

### 1.3 各主页面结构

#### 推荐 / 首页（`lib/pages/popular/popular_page.dart`）
- `Scaffold` + `CustomScrollView`，`SliverAppBar(pinned, stretch, expandedHeight: 120, elevation 0, backgroundColor: colorScheme.surface)`（`popular_page.dart:160-237`）。
- **标题即分类下拉**：`KazumiMenuButton(animated: true)`（菜单最大 `240×350`），选项为「热门番组」+ 15 个默认题材标签（`popular_page.dart:193-226`；标签表见 `lib/utils/constants.dart:206-222`：日常、原创、校园、搞笑、奇幻、百合、恋爱、悬疑、热血、后宫、机战、轻改、偶像、治愈、异世界）。展开时字号 28 / `w700`，收起时 20 / `w500`，随滚动插值（`popular_page.dart:176-183`）。
- 右侧 actions：搜索（仅竖屏）、历史记录（`Icons.history` → `/settings/history/`）、桌面端无系统标题栏时的关闭按钮（`popular_page.dart:239-259`）。
- 加载更多：4px 高 `LinearProgressIndicator`，300ms `AnimatedOpacity` 淡入淡出（`popular_page.dart:74-84`）。
- **网格**：`crossAxisCount` 竖屏 3 / 宽 >600 为 5 / >840 为 6；`crossAxisSpacing: 8`、`mainAxisSpacing: 6`、外边距 8；`mainAxisExtent = 宽/列数/0.65 + 缩放后 32`（`popular_page.dart:126-158`）。卡片为 `BangumiCardV`（§3.1）。
- 右下 `FloatingActionButton`（`Icons.arrow_upward`）350ms `easeOut` 回到顶部（`popular_page.dart:118-122`）。
- 网络失败时展示 `BangumiMirrorErrorWidget` 占位（400 高），可重试或去设置（`popular_page.dart:89-108`）。

#### 时间表（`lib/pages/timeline/timeline_page.dart`）
- `DefaultTabController(length: 7, initialIndex: 今天.weekday-1)`（`timeline_page.dart:136-142`）。
- `SysAppBar(toolbarHeight: 72)`：宽屏标题「时间表」（`headlineSmall` + `w700`），窄竖屏则把「季度选择器」直接放进 AppBar（`timeline_page.dart:179-200, 182-188`）；右侧一个带筛选计数徽标的选项按钮，弹出 `_TimelineOptionsSheet`（排序/筛选，`showAdaptiveBottomSheet`，`maxHeightFactor .8`，`timeline_page.dart:124-132, 190-198`）。
- 顶部：季度选择器（点击弹出「放送季度」底部面板：年份 `ContentSection` + 每季 4 个 `TextButton`，选中 `secondaryContainer`，`timeline_page.dart:52-122`），副标题「x — y 月 · 每周放送」`bodyMedium/onSurfaceVariant`（`timeline_page.dart:357-362`）。
- **周选择器**（`timeline_week_selector.dart:19-88`）：外层 `surfaceContainerLow` 圆角 28、内边距 4；`TabBar` 7 个 tab（「周一…周日」，今天显示「今天」+ 第二行当日部数），指示器为 `primary` 实心胶囊（圆角 24），`TabIndicatorAnimation.elastic`。
- 内容：`NestedScrollView` + `TabBarView` 7 天，每天 `SliverGrid`，列数 `((contentWidth+12)/(minCardWidth+12)).floor().clamp(1,3)`，`minCardWidth` 340（大字号 440）；卡片间距 12（`timeline_page.dart:148-157, 367-432`）。内容最大宽 1280，左右留白 16/24 居中（`timeline_page.dart:151-154`）。
- 卡片用 `BangumiTimelineCard`（横向信息卡，§3.1）；空状态 `GeneralEmptyState`（过滤后为「没有符合筛选的番剧」+「清除筛选」tonal 按钮）（`timeline_page.dart:384-403`）。

#### 追番（`lib/pages/collect/collect_page.dart`、`collect_library_view.dart`、`collect_library_controls.dart`、`collect_library_card.dart`）
- `SysAppBar(toolbarHeight: 72)` 标题「追番」+ 右侧 tonal「同步」按钮（`Icons.sync_rounded`）（`collect_page.dart:108-135`）。
- 分类条：可横向滚动的 `TabBar`，`indicatorSize: tab`、指示器 `primary` 胶囊（圆角 24）、`TabIndicatorAnimation.elastic`、无 splash，选中文字 `w700`，tab 高 48、最小宽 64（`collect_library_controls.dart:14-76`）。
- 工具行：搜索框（`SearchBar`，`elevation 0`、底色 `surfaceContainerLow`、最小高 48，宽屏最大宽 360；窄屏折叠成图标按钮展开）+ 排序菜单 + **卡片/列表布局切换** `ConnectedButtonGroup`（`collect_library_view.dart:255-340`）。
- 布局：卡片模式竖屏固定 3 列、横屏按最小宽 136/172 自适应 1–6 列，间距 8/12/16（`collect_library_view.dart:446-490`）；列表模式为 1–多列的分栏行（`collect_library_view.dart:384-436`）。
- 默认布局可在「界面设置 → 追番默认布局」设定（`lib/pages/settings/interface_settings.dart:80-91`）。

#### 我的（`lib/pages/my/my_page.dart`、`my_space_view.dart`）
- `SysAppBar(toolbarHeight: 72)` 标题「我的」+ 右侧「设置」`FilledButton.tonalIcon`（`Icons.tune_rounded`，底色 `surfaceContainerHigh`）（`my_page.dart:66-98`；`my_space_view.dart:603-627`）。
- `MySpaceView`：左右留白 16（<600）/ 32，内容最大宽 1120；可用宽 ≥840 且非大字号时用 **宽布局**，否则 **紧凑布局**（`my_space_view.dart:33-57`）。
  - **宽布局**：`个人中心` 大标题（`displaySmall`, `w800`）+ `MaterialShapes.sunny` 徽章 64（`my_space_view.dart:355-385`）；「观看统计」面板（`surfaceContainerHigh`，圆角 **48**，数字 `displaySmall w800` + tabular figures，中间 `auto_awesome_rounded` 点缀）（`my_space_view.dart:230-353`）；「规则设置」主入口瓦片（`primary` 底 + `onPrimary` 文字，圆角 **左上 28 / 右上 64 / 左下 28 / 右下 28**，`clover4Leaf` 徽章 80）（`my_space_view.dart:387-443`）；历史记录（`secondaryContainer`）、离线下载（`tertiaryContainer`）、同步备份/存储管理（`surfaceContainer`）四块 `_ToolTile`；「偏好设置」面板内是 外观/播放/弹幕 三段 `_PreferenceAction`（`secondaryContainer`，首尾圆角 24、中间 8）（`my_space_view.dart:499-601`）；底部「关于 Kazumi」胶囊按钮（`my_space_view.dart:125-144`）。
  - **紧凑布局**：观看统计面板改为 `primaryContainer` 圆角 28 的「观看足迹」卡（带 `sunny` 徽章、竖分隔线）（`my_space_view.dart:244-321`）→ 历史记录/离线下载两宫格 → 两个 `ContentSection.group`：「内容与偏好」（规则设置/外观设置/播放设置/弹幕设置）、「数据与应用」（同步备份/存储管理/关于 Kazumi）（`my_space_view.dart:150-228`）。
- 所有入口最终都跳到 `/settings/...` 下的页面（`my_page.dart:53-64`）。

#### 设置（`lib/pages/settings/settings_page.dart`）
- **宽屏（>600）**：左侧 280 宽的设置导航栏 + 右侧内嵌内容面板（`settings_page.dart:222-276`）；导航项高 56、圆角 28、选中 `secondaryContainer`/`onSecondaryContainer`，未选中 `onSurfaceVariant`（`settings_page.dart:356-404`）。
- **窄屏**：整页列表，用 `ContentSection.group` 分组卡片 + `SettingsCategoryTile`（`settings_page.dart:334-349, 279-300`）。
- **分组与条目**（`settings_page.dart:32-125`）：
  - 播放：播放设置（解码、渲染与播放行为）/ 弹幕设置 / 操作设置（播放器按键映射）
  - 资源：规则管理（番剧资源规则）/ 下载设置（并发数与弹幕缓存）
  - 应用：外观设置（主题、配色与字体）/ 界面设置（启动、窗口行为与展示信息）/ 同步设置 / 网络设置（访问加速与代理）
  - 其他：更新设置 / 存储与日志 / 关于
- 子页统一用 `SettingsDetailScaffold`：内嵌时透明 `AppBar(toolbarHeight: 64, titleTextStyle: headlineSmall)`，独立打开时用 `SysAppBar`（`lib/bean/settings/settings_detail_scaffold.dart:47-89`）；列表项用分段列表 `SplitListRow`（外圆角 16、内圆角 4、行间距 2，`lib/bean/widget/split_list_row.dart:8-20`）。
- 外观设置内容（`theme_settings_page.dart:128-284`）：深色模式（跟随系统/浅色/深色）、配色方案（`AlertDialog` + `PaletteCard` 网格）、动态配色开关、使用系统字体开关（说明「关闭后使用 MI Sans 字体」）、OLED 优化（「深色模式下使用纯黑背景」）、桌面端「使用系统标题栏」、Android「屏幕帧率」。

#### 番剧详情（`lib/pages/info/info_page.dart`）
- `NestedScrollView` + `SliverAppBar.medium`：`expandedHeight = 308 + kTextTabBarHeight + kToolbarHeight`，标题为番剧中文名，`leading` 返回，`actions` 为追番按钮（滚动后出现）+ 更多菜单（`InfoActionsMenu`）+ 桌面关闭按钮（`info_page.dart:347-456`）。
- **头部背景**：封面图降采样 0.5、`ImageFilter.blur(sigma 15)`、`BlendMode.modulate` 白色 0.4 透明度，上 80% 不透明 → 底部 48px 渐隐到 `scaffoldBackgroundColor`（`info_page.dart:498-603`）。
- 头卡 `BangumiInfoCardV`：高 300、最大宽 950；标题 `headlineSmall`；左封面 `AspectRatio 0.65`（Hero 共享元素过渡），中间「放送开始 / 人评分 / Bangumi Ranked」数值 `20 bold primary` + `RatingBarIndicator` 5 星（每星 20，`primary`）+ 追番按钮 120×40，宽屏（≥600）再显示评分分布图 `BangumiRatingChart`（`lib/bean/card/bangumi_info_card.dart:26-197`；`info_page.dart:184-190`）。
- 下方 `TabBar(isScrollable, tabAlignment: center, dividerHeight: 0)` 5 个标签：**概览 / 吐槽 / 角色 / 关联 / 制作人员**（`info_page.dart:47-53, 448-454`）。
- 右下 `FloatingActionButton.extended`「开始观看」（`Icons.play_arrow_rounded`），点击弹出换源面板 `SourceSheet`（`showAdaptiveBottomSheet`，`maxHeightFactor .88`）；无规则时提示并可跳规则管理（`info_page.dart:318-336, 488-493`）。

#### 播放 / 选集（`lib/pages/video/*`、`lib/pages/player/*`）
- `VideoPageLayout`（`video_page_layout.dart:24-60`）：`fillsWindow = fullscreen || isPip || 宽 > 高`。竖屏：上方 16:9 播放器 + 下方 tabs；横屏/全屏：播放器铺满，右侧叠加 `VideoSidePanel`。
- 下方 tabs 为 `PlayerContentTabs`：`ConnectedTabs(['选集', '评论'])`（分段连接按钮组，`player_content_tabs.dart:38-44`）+ 侧栏打开时的关闭按钮（`IconButton.filledTonal` 40×40）。
- `VideoSidePanel`：宽 `min(90% 宽, clamp(宽/3, 320, 420))`，`surface` 底，左上/左下圆角 28，左侧遮罩渐变 `black 0.5 → transparent`（`video_side_panel.dart:88-127`）。
- `EpisodeSelectionPanel`：`surface` 底；标题 `titleLarge w700`；多线路时 `SplitListSelectorCard`（「播放线路 · 共 N 条」，`Icons.alt_route_rounded`）；吸顶工具条（范围条 + 排序/视图切换）；**剧集格** `_EpisodeGridTile`：未选中 `surfaceContainerLow` 圆角 16（hover 12，按下 8），选中 `primary` 底 `onPrimary` 字且圆角 = 高度一半（胶囊），选中字重 `w700`；下载中底部 3px 进度条、角标 12px 图标（`episode_selection_panel.dart:284-345, 668-803`）。
- 播放器控制层见 §3.6。

#### 规则管理（`lib/pages/plugin_editor/plugin_view_page.dart`）
- `SettingsDetailScaffold`，标题「规则管理」（多选时变「已选择 N 条」），actions：批量选择（`checklist_rounded`）或删除（`delete_outline_rounded`）；长按卡片进入多选（`plugin_view_page.dart:192-221, 389-392`）。
- 主体 `ReorderableListView`（最大宽 1000，内边距 16/12/16/24）：
  - `header`：`RulePageIntro`（`primaryContainer` 底、圆角 32、内边距 24；标题 `headlineMedium w700` + 32px 图标 + 描述 `bodyMedium`；操作区「添加规则」FilledButton + 「规则仓库」tonal，最小 120×48）（`plugin_view_page.dart:254-277`；`rule_management_widgets.dart:23-73`）。
  - 搜索框（`surfaceContainerHighest` 填充、圆角 16、无边框、聚焦 2px `primary` 描边，`rule_management_widgets.dart:126-145`）。
  - `FilterChip`：「全部 N」「可更新 N」+ `TextButton`「更新全部」（`plugin_view_page.dart:292-334`）。
  - 列表项 `RuleCard`（§3.4），右侧 `more_horiz_rounded` 菜单（编辑/测试/检查更新/分享/上移/下移/删除，菜单圆角 20）与拖拽手柄 `drag_indicator_rounded`（`plugin_view_page.dart:375-484`）。
- 规则仓库 `/settings/plugin/shop` 复用同一套 `RuleCard`、搜索与 FilterChip（`plugin_catalog_view.dart:175-330`）。

#### 规则编辑（`lib/pages/plugin_editor/plugin_editor_page.dart`）
- `SettingsDetailScaffold` 标题「规则编辑器」，内容最大宽 900（`plugin_editor_page.dart:430-456`）。
- 顶部 `RulePageIntro`（新规则标题「编写新规则」，副标题为「搜索 XPath · 选集 XPath」模式摘要），错误时显示 `errorContainer` 圆角 20 横幅（`plugin_editor_page.dart:447-471`；`rule_management_widgets.dart:4-21`）。
- **4 段分段控件** `EditorChoiceGroup`：基本 / 搜索 / 选集 / 高级（`plugin_editor_page.dart:472-481`）。
- 主体 `RuleSection` 卡（`surfaceContainerLow`、圆角 28、内边距 20；标题 `titleLarge w600` + `primary` 图标）（`rule_management_widgets.dart:75-124`），字段间距 20；「搜索/选集」内再嵌「XPath / API」分段与 `EditorAnimatedSection` 切换（`plugin_editor_page.dart:530-595`）。
- 底部固定操作栏：`surfaceContainerLow`，左「测试规则」tonal（`science_outlined`）、右「保存」Filled（`check_rounded`），高 48，最大宽 900 居中（`plugin_editor_page.dart:490-526`）。

#### 搜索（`lib/pages/search/search_page.dart`）
- `SysAppBar(backgroundColor: transparent, title: '番剧搜索')`；内容宽 `min(已搜索 ? 1120 : 760, 宽 - 2×边距)` 居中，边距 20（<700）/32（`search_page.dart:372-395`）。
- `SearchBar`：`minHeight 64`、`elevation 0`、底色 `surfaceContainerHigh`，左搜索图标，右清空 + 以图搜番（`image_search_rounded`），hint「搜索番剧名称」（`search_page.dart:137-171`）。
- 未搜索的发现态：「按条件查找」ListTile（圆角 20，副标题「题材、放送时间与评分」）+「最近搜索」（最多 10 条，ListTile 圆角 16，管理/清空）（`search_page.dart:179-249`）。
- 结果态：标题行「搜索结果」+ 排序菜单（热度/排名/评分/匹配）+ 筛选图标（有激活筛选时 `Badge` 6px 小圆点）；副行「N 部番剧 · 隐藏 M 部」+ 筛选摘要；网格列数 `max(2, 宽/180)`，间距 12/20；卡片圆角 16、封面比例 0.7、标题 `titleSmall w600`、评分 `star_rounded` + `labelMedium`（`search_page.dart:251-368`；`search_widgets.dart:71-201`）。
- 筛选面板（`search_filter_sheet.dart:198-410`，自适应底部面板 `maxHeightFactor .9`）：排序、题材标签 `FilterChip`、放送时间（季度下拉/自定义日期/星期 `FilterChip`）、评分与排名 `RangeSlider`、收藏状态开关（隐藏看过/抛弃）、底部「重置」+「查看结果」。

#### 首次引导（`lib/pages/onboarding/onboarding_page.dart`）
- `PageView` 多步（免责声明/镜像设置/规则商店/更新源），进度条 + 「第 x / N 步」；底部「退出/上一步」`TextButton`（88×56）+ 主按钮 `FilledButton.icon`（176×56，箭头在尾部）；切页 400ms `easeInOutCubicEmphasized`；最大宽 1184（`onboarding_page.dart:106-117, 137-180, 254-300`）。

---

## 2. 设计语言

### 2.1 主色与配色机制（结论：只有种子色是硬编码的）

- 主题构造：`ThemeData(useMaterial3: true, fontFamily: ..., brightness: ..., colorSchemeSeed: color, progressIndicatorTheme: progressIndicatorTheme2024, sliderTheme: sliderTheme2024, pageTransitionsTheme: pageTransitionsTheme2024)`（`lib/app_widget.dart:140-156`）。所有 `primary/secondary/tertiary/*Container/surface*` 角色都由 Material 3 色调算法从种子生成，**源码中没有其他主色 hex 常量**（除种子与 OLED 变体外）。
- **9 套预设种子**（`lib/bean/settings/color_type.dart:3-13`）：默认 `Colors.green`（`#4CAF50`）、青色 `Colors.teal`、蓝色 `Colors.blue`、靛蓝色 `Colors.indigo`、紫罗兰色 `Color(0xff6750a4)`（即 M3 基线紫）、粉红色 `Colors.pink`、黄色 `Colors.yellow`、橙色 `Colors.orange`、深橙色 `Colors.deepOrange`。存储 `'default'` 时回落 `Colors.green`（`app_widget.dart:132-138`）。
- **动态配色**：`DynamicColorBuilder`（`dynamic_color` 包，`pubspec.yaml:49`）在 `useDynamicColor && 平台提供 scheme` 时用系统 `ColorScheme` 直接替换种子（`app_widget.dart:262-282`）；iOS 上开关禁用，说明文字「动态配色仅支持安卓12及以上和桌面平台」（`theme_settings_page.dart:196-208, 230`）。
- **深浅色**：`ThemeMode.system/light/dark`（默认 system，`lib/bean/settings/theme_provider.dart:6, 14-20`）；两套 `ThemeData` 同时构建（`app_widget.dart:106-121`）。
- **OLED 优化**：`oledDarkTheme()` 把深色主题的 `scaffoldBackgroundColor`、`surface` 改为纯黑，`onPrimary/onSecondary` 改黑、`onSurface` 改白（`lib/utils/theme.dart:3-13`）；可叠加在动态配色之上（`app_widget.dart:280-282`）。
- **配色选择弹窗**：`AlertDialog` 内 `Wrap` 排列 `PaletteCard`（70×70，用 `Hct` 从种子推导 primary/tertiary/primaryContainer 三块色板，选中显示 25px 圆底对勾）（`lib/bean/card/palette_card.dart:20-85`；`theme_settings_page.dart:145-195`）。
- 组件层用色规律（源码可查）：
  - 页面底色 `surface` / `scaffoldBackgroundColor`；卡片面 `surfaceContainerLow`（最常用）；输入框/强调面 `surfaceContainerHighest`/`surfaceContainerHigh`/`surfaceContainer`；导航栏底色 `surfaceContainer`。
  - 强调入口/引导头图 `primaryContainer` + `onPrimaryContainer`；次级/选中 `secondaryContainer` + `onSecondaryContainer`；第三强调 `tertiaryContainer`；错误 `errorContainer`。
  - 次要文字统一 `onSurfaceVariant`；分区标题 `primary`（`SectionHeader`，`lib/bean/widget/content_section.dart:6-38`）。

### 2.2 字体与字号层级

- 字体声明：`pubspec.yaml:164-167` —— family `MI_Sans_Regular` → `assets/fonts/MiSans-Regular.ttf`；常量 `customAppFontFamily = "MI_Sans_Regular"`（`lib/utils/constants.dart:13`）。
- 默认使用 Mi Sans；「外观设置 → 使用系统字体」关闭时用 Mi Sans，开启则 `fontFamily: null` 用系统默认（`theme_provider.dart:38-41`；`theme_settings_page.dart:209-228`）。README 说明 Mi Sans 版权归小米（`README.md:166`）。
- 只嵌了 Regular 一个字重，粗体靠 Flutter 合成/字体回退；源码中大量使用 `FontWeight.w500/w600/w700/w800`。
- 字号层级（均为 M3 `textTheme` 角色 + 少量覆写）：
  - 页面大标题（我的「个人中心」、统计数字）：`displaySmall` + `w800`（`my_space_view.dart:339-343, 364-370`）。
  - 首页可收缩标题：`headlineMedium` 覆写 28→20，`w700→w500`（`popular_page.dart:181-183, 215-218`）。
  - 页面 AppBar 标题（时间表/追番/我的）：`headlineSmall` + `w700`（`timeline_page.dart:184-187`；`collect_page.dart:114-118`；`my_page.dart:71-76`）；规则引导卡标题 `headlineMedium w700`（`rule_management_widgets.dart:53-56`）。
  - 卡片/分区标题：`titleLarge w600/w700`（`rule_management_widgets.dart:107-109`；`episode_selection_panel.dart:323-327`）、`titleMedium w700`（`rule_card.dart:100-103`；`my_space_view.dart:485-487`）。
  - 正文：`bodyLarge`（设置项标题）、`bodyMedium`（描述，`onSurfaceVariant`）、`bodySmall`（元信息，12px 在时间表卡上显式指定，`bangumi_timeline_card.dart:131-135`）。
  - 标签：`labelLarge`（按钮/导航文字）、`labelMedium`（统计说明）、`labelSmall`（规则标签，`w600`，`rule_card.dart:178-182`）。
  - 个别覆写：番剧卡标题 `w500` + `letterSpacing 0.3`、`textScaler` 上限 1.1（`bangumi_card.dart:59-63`）；时间表卡标题 16/w700/行高 1.5（`bangumi_timeline_card.dart:28-29, 118-123`）；播放器弹幕输入 15（桌面）/13（移动）（`player_item_panel.dart:235-236`）；数字统一 `FontFeature.tabularFigures()`（`my_space_view.dart:343`；`episode_selection_panel.dart:758`）。

### 2.3 圆角、卡片、阴影、间距

- 全局尺寸常量 `StyleString`（`lib/utils/constants.dart:5-11`）：`cardSpace = 8`、`safeSpace = 12`、`mdRadius = 10`、`imgRadius = 12`、`aspectRatio = 16/10`。
- 圆角谱系（源码实证）：
  - 小：4（分段列表内角）、8（按钮按下/进度气泡/规则标签）、10、12（封面小图）、16（`TonalCard`、输入框、搜索卡、列表行外角）、20（规则卡选中、底部 sheet 错误条、菜单圆角、追番卡）、24（Tab 指示胶囊）、28（`RuleSection`、`RuleCard`、时间表卡、底部面板顶角、设置导航项、侧栏）、32（`RulePageIntro`）、48（我的统计面板）、64（规则设置瓦片右上角）。
  - 胶囊 `StadiumBorder`：评分角标（`bangumi_timeline_card.dart:219-222`）、`StateActionButton` 静止态（`state_presentation.dart:84-88`）。
- **卡片一律 `elevation: 0`**（`bangumi_card.dart:14-17`；`bangumi_timeline_card.dart:73-80`；`rule_card.dart:47-59` 用 `AnimatedContainer`），层级靠色调面而非阴影；唯一可见的"浮起"是 `FloatingActionButton`（默认 elevation）。
- 间距习惯：页面水平边距 16（紧凑）/24–32（宽屏）；卡片内边距 12–24；列表项间距 2（分段列表）/8（规则卡 `EdgeInsets.only(bottom: 8)`，`rule_card.dart:43-44`）；网格间距 8–12（首页 8/6、时间表 12、追番 8/12/16）。
- 底部面板：顶圆角 28，宽屏最大宽 `min(0.72×宽, 640)`，竖屏手机全宽（`lib/bean/dialog/adaptive_bottom_sheet.dart:10-34`）。

### 2.4 图标风格

- 统一 **Material Icons**，绝大多数用 **Rounded** 变体（`*_rounded`），少数用 outlined 作为未选中态（导航 `home_outlined/timeline_outlined/favorite_outlined/settings_outlined`）。常见图标：`search_rounded`、`tune_rounded`、`extension_rounded`、`history_rounded`、`palette_rounded`、`chevron_right_rounded`、`arrow_forward_rounded`、`drag_indicator_rounded`、`more_horiz_rounded`、`check_rounded`、`close_rounded`、`play_arrow_rounded`、`star_rounded`。
- 装饰性徽章用 `material_new_shapes` 的 `MaterialShapes`（`cookie4Sided` 默认、`sunny`、`clover4Leaf`）通过 `ClipPath` 裁切（`lib/bean/widget/state_presentation.dart:4-51`；`my_space_view.dart:255-262, 374-381, 430-437`）。
- 应用图标/Logo 为 `assets/images/logo/*`（README 注明出自 Yuquanaaa 的 Pixiv 作品，非自由授权，`README.md:160-165`）；弹幕开关/设置另有内嵌 SVG（`assets/images/danmaku_off.svg`、`danmaku_setting.svg`，`constants.dart:187-192` 内嵌 on 状态 SVG）。

### 2.5 动效

- **弹簧（M3 Expressive motion）**：`ExpressiveMotion.defaultSpatial`（stiffness 380, ratio 0.8）、`fastSpatial`（800, 0.6）、`defaultEffects`（1600, 1.0）（`lib/bean/widget/expressive_motion.dart:6-24`）；`SpringBuilder` 用 `SpringSimulation` 驱动数值（`expressive_motion.dart:37-93`），`ConnectedButtonGroup`/`SplitListRow`/底部面板使用。
- **按压反馈**：我的页 `_ExpressiveAction` 按下缩放 0.97、圆角收成 16（150ms 按下 / 300ms 回弹 `easeOutBack`），overlay 用前景色 10%/12%/8% 透明度（`my_space_view.dart:647-721`）；`StateActionButton` 胶囊→按下变圆角 8/12（200ms）（`state_presentation.dart:78-93`）；规则卡选中圆角 28→20、220ms `easeInOutCubicEmphasized`（`rule_card.dart:40-59`）；剧集格圆角 16→12（hover）→8（按下），200ms（`episode_selection_panel.dart:724-738`）。
- **页面转场**：Android/iOS/macOS 用 `CupertinoPageTransitionsBuilder`，Linux/Windows 用 `FadeUpwardsPageTransitionsBuilder`；设置内嵌面板额外用 `FadeForwardsPageTransitionsBuilder`（`constants.dart:29-47`）；Tab 切换 70ms 淡入（`index_module.dart:27-32`）；图片预览 220ms 淡入（`index_module.dart:34-39`）。
- **底部面板**：250ms 进入 / 200ms 退出，`Easing.legacyDecelerate`（`adaptive_bottom_sheet.dart:36-42`）；侧栏用 `SidePanelTransition` + `FadeTransition(easeIn)`（`video_side_panel.dart:28-33, 103`）；引导页切页 400ms `easeInOutCubicEmphasized`（`onboarding_page.dart:111-115`）。
- **Tab 指示器**：时间表周选择器与追番分类条用 `TabIndicatorAnimation.elastic`（`timeline_week_selector.dart:43`；`collect_library_controls.dart:37`）。
- 全局尊重系统「减少动画」：`MediaQuery.disableAnimationsOf(context)` 时时长归零（`rule_card.dart:40-42`、`expressive_motion.dart:67-70`、`adaptive_bottom_sheet.dart:83-85` 等）。
- 列表滚动到顶：首页 FAB 350ms `easeOut`、切换标签 250ms `easeOut`（`popular_page.dart:119-120, 263-264`）；加载更多条 300ms 淡入淡出（`popular_page.dart:76-78`）。

### 2.6 移动端 vs 桌面端差异

| 维度 | 移动端 | 桌面端（`isDesktop()` = Windows/macOS/Linux，`lib/utils/device.dart:26-28`） |
|---|---|---|
| 主导航 | 竖屏底部 `NavigationBar` | 横屏/宽窗 `NavigationRail` + 搜索 FAB；内容区左圆角 16 |
| 首页搜索入口 | AppBar 右侧搜索图标 | 侧栏 FAB（首页 actions 里隐藏，`popular_page.dart:241-246`） |
| 顶栏 | `AppBar`；`statusBarColor/navigationBarColor` 透明，按明暗切图标亮度（`sys_app_bar.dart:73-81`） | `SysAppBar` 支持 `onPanStart → windowManager.startDragging()` 拖拽窗口；无系统标题栏时追加 `CloseButton`；macOS 预留 22px 顶距（`sys_app_bar.dart:30-37, 47-48, 87-96`） |
| 窗口行为 | — | 关闭拦截：退出 / 最小化到托盘 / 每次询问（`app_widget.dart:192-230`；`interface_settings.dart:104-123`）；系统托盘（`app_widget.dart:45-51, 171-189`）；Windows 标题栏亮度同步（`app_widget.dart:158-169`） |
| 外观设置 | Android 额外有「屏幕帧率」 | 额外有「使用系统标题栏」；动态配色支持（`theme_settings_page.dart:250-280`） |
| 设置页布局 | 列表 → 子页推入 | >600 宽时左侧 280 导航栏 + 右侧面板 |
| 播放器 | 竖屏上下分栏；右侧滑出控制条；弹幕输入圆角 20、字号 13（`player_item_panel.dart:235-236, 255, 511-532`） | 圆角 8、字号 15、最大宽 500；控制条直接铺开（`player_item_panel.dart:229-231, 255, 682`） |
| 动态配色 | 仅 Android 12+ | 支持（说明文字 `theme_settings_page.dart:230`） |
| 布局断点 | `LayoutBreakpoint.compact = 600×480`、`medium = 840×900`（`constants.dart:62-65`） | 同左；首页列数 3/5/6（`popular_page.dart:127-133`） |

---

## 3. 关键组件样式

### 3.1 番剧卡片（三套）

**A. 竖版封面卡 `BangumiCardV`（首页）**（`lib/bean/card/bangumi_card.dart:7-84`）
- `Card(elevation: 0, clipBehavior: antiAlias, margin: 0)` + `InkWell` → `/info/`。
- 封面 `AspectRatio 0.65`，`Hero(tag: bangumiItem.id, transitionOnUserGestures: true)` 共享元素过渡；图片 `NetworkImgLayer` 淡入淡出 120ms（`network_img_layer.dart:125-128`）。
- 标题在封面下方 `Padding(5,3,5,1)`，`DefaultTextStyle` + `w500` + `letterSpacing 0.3`，按可用高度算 1–3 行，超出省略号（`bangumi_card.dart:55-81`）。
- 无角标、无评分、无进度 —— 首页卡片是极简的「封面 + 标题」。

**B. 横向信息卡 `BangumiTimelineCard`（时间表）**（`lib/bean/card/bangumi_timeline_card.dart`）
- `Card(elevation 0, color: surfaceContainerLow, 圆角 28)`，内边距 12（`bangumi_timeline_card.dart:26-27, 73-87`）。
- 左封面宽 88（紧凑 80），圆角 16（28−12），空图占位 `surfaceContainerHighest` + `movie_outlined`（`bangumi_timeline_card.dart:167-198`）。
- 右栏：标题 `titleMedium` 覆写 16 / `w700` / 行高 1.5，最多 2 行；元信息「N 话 · 标签1 · 标签2」`bodySmall` 12px `onSurfaceVariant`，最多 3 个（`bangumi_timeline_card.dart:51-67, 114-137`）。
- 底部（可配）：评分胶囊 `secondaryContainer` 底 + `star_rounded` 16px + 数值 `w700`（`StadiumBorder`，padding 10×6）；「正在追」显示 `bookmark_rounded` 20px `primary`（`bangumi_timeline_card.dart:138-162, 200-241`）。无评分显示「暂无评分」。

**C. 追番封面卡 `_CollectPosterCard`（追番页）**（`lib/pages/collect/collect_library_card.dart:107-266`）
- `Material(color: surfaceContainerLow, 圆角 16（紧凑）/20)`；封面 `AspectRatio 0.65`。
- 封面下：标题 `bodyMedium` 13/14 `w600` 行高 1.35，最多 2 行；详情行「评分 · 状态」`onSurfaceVariant`；右侧更多菜单按钮（圆角 16/20）。
- 列表模式 `_CollectListTile`（同文件 268 起）。

**D. 搜索卡 `_SearchResultCard`**（`lib/pages/search/search_widgets.dart:128-201`）：圆角 16，封面比例 0.7，标题 `titleSmall w600` 2 行，元信息行 `star_rounded` 14px `primary` + 评分 + 年份 `labelMedium`。

### 3.2 搜索框

- **搜索页**：`SearchBar(minHeight 64, elevation 0, backgroundColor: surfaceContainerHigh, padding: 水平 8)`，leading 搜索按钮，trailing 清空 + 以图搜番（`search_page.dart:137-171`）。
- **追番页**：`SearchBar(minHeight 48, elevation 0, backgroundColor: surfaceContainerLow, padding: 水平 16)`，最大宽 360（`collect_library_view.dart:314-340`）。
- **规则管理**：普通 `TextField` + 统一装饰 `ruleInputDecoration`：`filled: true`、`fillColor: surfaceContainerHighest`、`contentPadding 20×18`、圆角 16、无边框、聚焦 2px `primary` 描边（`rule_management_widgets.dart:126-145`；`plugin_view_page.dart:278-290`）。

### 3.3 筛选 / 分类

- **首页分类**：标题下拉菜单（`KazumiMenuButton` + `KazumiMenuItem`，选中项 `primary` 文字，破坏性项 `error` 文字，项最小 144×48）（`popular_page.dart:194-226`；`lib/bean/widget/kazumi_menu.dart:6-11, 66-113`）。
- **时间表筛选**：AppBar 选项按钮（`_TimelineOptionsButton`）显示当前排序标签与激活筛选计数徽标，点击弹出底部面板 `_TimelineOptionsSheet`：排序（热度优先 / 评分优先 / 默认顺序）与「显示范围」分组（`SwitchListTile` 开关）（`lib/pages/timeline/timeline_options.dart:5-9, 13-66, 87-125`）；空结果提供「清除筛选」（`timeline_page.dart:190-198, 389-401`）。
- **追番分类**：`TabBar` 胶囊指示器（§1.3）。
- **搜索筛选**：`_SearchFilterSheet` —— 自适应底部面板内按 `_SearchFilterGroup` 分组（题材 `FilterChip`、放送时间、`RangeSlider` 评分/排名、收藏状态 `Switch`），底部「重置」`TextButton` + 「查看结果」主按钮（`search_filter_sheet.dart:108-160, 198-410, 414-452`）。
- **规则管理筛选**：`FilterChip`「全部 N」「可更新 N」（`plugin_view_page.dart:297-306`）。

### 3.4 规则管理列表

- `RuleCard`（`lib/bean/card/rule_card.dart:3-157`）：
  - 容器：`AnimatedContainer` 220ms；未选中 `surfaceContainerLow` 圆角 28、透明描边；选中 `secondaryContainer` 圆角 20、`secondary` 2px 描边；底部外边距 8；内边距 14。
  - 图标盒：48×48，未选中/已安装 `primaryContainer`→`secondaryContainer`，圆角 16（已安装 24），图标 `extension_rounded`（选中时 `check_rounded`）。
  - 标题 `titleMedium w700`（最多 2 行）；副标题为站点 host（`bodySmall onSurfaceVariant`）；标签 `Wrap(spacing 6, runSpacing 6)`；说明 `bodySmall`。
  - `RuleTag`：padding 8×3、圆角 8、`labelSmall w600`（`rule_card.dart:159-184`）；实际配色：版本 `surfaceContainerHighest/onSurfaceVariant`、「可更新」`secondaryContainer`、「搜索通过」`tertiaryContainer`（`plugin_view_page.dart:393-409`）。
  - 窄宽（<300 或大字缩放 >20）时 trailing 折到下一行右对齐（`rule_card.dart:70-71, 128-148`）。
  - 拖拽手柄 48×48 `drag_indicator_rounded`；长按进入多选，多选时 trailing 变 `Checkbox`（`plugin_view_page.dart:410-433`）。

### 3.5 底部 / 侧边导航

- 底部：Material 3 `NavigationBar`（默认高度与指示器胶囊），4 项，文字「推荐/时间表/追番/我的」（`menu.dart:142-167`）。
- 侧边：`NavigationRail(backgroundColor: surfaceContainer, groupAlignment: 1, labelType: selected)`，顶部搜索 FAB（elevation 0）（`menu.dart:181-215`）；设置页内还有独立的 280 宽二级导航（`_RailDestination` 56 高、圆角 28、`secondaryContainer` 选中底）（`settings_page.dart:356-404`）。

### 3.6 播放器控制层（`lib/pages/player/player_item_panel.dart`、`player_progress_bar.dart`）

- 舞台纯黑（`video_page.dart:328-329`）；控制层叠在视频上，顶部遮罩高 50 `black45→transparent`，底部遮罩高 100 `transparent→black45`（`player_item_panel.dart:443-462, 573-597`）。
- 图标一律白色：返回 `arrow_back_rounded`、比例 `aspect_ratio_rounded`、选集面板 `menu_open_rounded`、播放/暂停、下一集 `skip_next_rounded`、全屏、画中画、更多 `more_vert`、截图、锁定面板；移动端右侧还有一条滑入的竖排控制条（`player_item_panel.dart:511-532, 681-790, 802-890, 992-1030`）。
- 弹幕输入框：`Colors.white38` 填充、白字、hint「发个友善的弹幕见证当下」/「已关闭弹幕」，圆角 8（桌面）/20（移动），「发送」按钮 `primaryContainer` 底 `onPrimaryContainer` 字（`player_item_panel.dart:224-297`）。
- 进度条：自绘 `CustomPaint`（缓冲/当前/拖拽态），拖动预览气泡 `black 0.85` 圆角 8，padding 20×12（`player_progress_bar.dart:214-247, 304+`）。
- HUD：快进时间、倍速、音量/亮度提示均位于顶部 25px 居中（`player_item_panel.dart:463-510`）。
- 面板显隐/锁定用 `SlideTransition` 上/下滑入；系统「减少动画」时直接切换 `Visibility`（`player_item_panel.dart:533-568`）。

### 3.7 其他通用样式（原型可直接复用）

- **空状态 `GeneralEmptyState`**：`StateIconBadge`（`cookie4Sided` 形，`secondaryContainer` 底，88/56）+ `titleLarge/titleMedium w700` + 操作 `Wrap`，最大宽 440（`lib/bean/widget/empty_state_widget.dart:4-73`）。
- **按钮 `StateActionButton`**：静止胶囊、按下变圆角 8/12；`tonal` 变体为 `FilledButton.tonalIcon`；最小 64×48（中号 56）（`state_presentation.dart:53-120`）。
- **分段列表 `SplitListRow` / `SplitListGroup`**：外角 16、内角 4、间距 2，hover 12、按下 16，选中/焦点强调（`split_list_row.dart:8-20, 75-95`）。
- **连接按钮组 `ConnectedButtonGroup`**：高 40、间距 2、内角 8、按下 4（`connected_button_group.dart:7-11`）；`ConnectedTabs` 用其实现「选集/评论」。
- **底部面板头 `MaterialBottomSheetHeader`**：标题 `titleLarge w700`、描述 `bodyMedium onSurfaceVariant`、右侧 `close_rounded` 图标按钮；内容 padding 24/0/24/24（`material_bottom_sheet.dart:3-82`）。
- **菜单 `KazumiMenuItem`**：破坏性 `error`、选中 `primary`（`kazumi_menu.dart:87-113`）。

---

## 4. 信息架构小结（给原型的直接映射）

- 一级信息：**推荐（发现）→ 时间表（按周）→ 追番（个人库）→ 我的（工具与设置）**；搜索与历史是推荐页的二级动作，详情页是「推荐/时间表/追番/搜索」的共同下游，播放页是详情页的下游，设置是「我的」的下游。
- 设置是"全部功能的收口"：播放/弹幕/按键、规则管理/下载、外观/界面/同步/网络、更新/存储/关于——`我的` 页只是把这些入口做成更可视化的瓦片（`my_page.dart:53-64`）。
- 内容容器宽度惯例：详情 950、规则列表 1000、设置 1000、规则编辑 900、我的 1120、搜索 760/1120、时间表 1280、引导 1184。
- 内容密度：移动端封面网格 3 列（追番固定 3 列）；宽屏 5–6 列（首页）；时间表信息卡 1–3 列。
- 设计"骨架"优先级（对 Takanashi 原型）：① M3 种子色 + 色调面层级（无阴影） ② Mi Sans ③ 28 圆角卡片 + 胶囊指示器 ④ 竖屏底栏 / 横屏侧栏 ⑤ Expressive 按压与弹簧 ⑥ 统一空状态与 tonal 按钮。

---

## 5. 素材出处与版本漂移说明

### 5.1 截图（README `README.md:28-41` 声明）
| 文件 | README 标注 | 永久链接（基线提交） |
|---|---|---|
| `static/screenshot/img_1.png` | homepage | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_1.png |
| `static/screenshot/img_2.png` | timetable | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_2.png |
| `static/screenshot/img_3.png` | details | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_3.png |
| `static/screenshot/img_4.png` | selection-page | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_4.png |
| `static/screenshot/img_5.png` | rules-manage（README 拼写 rules-mange） | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_5.png |
| `static/screenshot/img_6.png` | rules-edit | https://github.com/Predidit/Kazumi/blob/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_6.png |

Raw 形式：`https://raw.githubusercontent.com/Predidit/Kazumi/67a846c2742ecf4c72048e70026e05b85e44aa3d/static/screenshot/img_1.png`（把 `img_1` 换成 2–6）。也可用 `main` 分支 blob 链接（随仓库更新而变化）。

**人工核对结果（查看 img_1 / img_4 / img_5 / img_6 的实际画面）：**
- `img_1`：旧版首页 —— 左上角是绿色头发头像 Logo、右上搜索图标、下面一排横向分类 Chip（日常/原创/校园/搞笑）、3 列封面网格、右下角绿色返回顶部 FAB、底部 4 项导航。**当前代码已改为「标题即下拉菜单」**（`popular_page.dart:193-226`），无头像与 Chip 行。可借鉴的是配色与底部导航形态。
- `img_4`：竖屏播放页 —— 16:9 播放器 + 弹幕、下方「选集 / 评论」**下划线 Tab**、合集名 + 「播放列表1」、两列剧集圆角块。**当前代码 tab 改为连接分段按钮**（`player_content_tabs.dart:38-44`），剧集选中为 `primary` 胶囊。
- `img_5`：旧版规则管理 —— 无引导卡/搜索/筛选，卡片为带阴影、无明显图标盒，标签为「可更新」「搜索有效」。**当前代码为 elevation 0 圆角 28 + 48px 图标盒 + 搜索/FilterChip/拖拽排序**（`plugin_view_page.dart:247-434`，`rule_card.dart`）。
- `img_6`：旧版规则编辑器 —— 单页长表单（英文标签 Name/Version/BaseURL/SearchURL/SearchList…）+ 右下角绿色悬浮保存按钮。**当前代码为 4 段分段（基本/搜索/选集/高级）+ 分区卡片 + 底部测试/保存栏**（`plugin_editor_page.dart:430-528`）。
- `img_2`（时间表）、`img_3`（详情）因文件过大未逐像素核对，结构描述全部来自源码。

> 建议：原型引用截图时以「配色、底部导航、卡片气质」为主，布局细节以本文字节级证据为准，或直接从源码运行 v2.5.0 重新截图。

### 5.2 主题 / 颜色 / 字体 / 组件源码路径速查
| 主题 | 路径 |
|---|---|
| 主题构建与动态配色 | `lib/app_widget.dart:140-156, 262-300` |
| OLED 纯黑主题 | `lib/utils/theme.dart:3-13` |
| 主题状态（模式/动态色/字体） | `lib/bean/settings/theme_provider.dart:5-42` |
| 9 套预设种子色 | `lib/bean/settings/color_type.dart:3-13` |
| 配色选择卡（Hct 推导） | `lib/bean/card/palette_card.dart:18-85` |
| 外观设置页 | `lib/pages/settings/theme_settings_page.dart:128-284` |
| 字体声明 / 字体常量 | `pubspec.yaml:164-167`；`lib/utils/constants.dart:13` |
| 尺寸常量 / 断点 / 转场 / 标签表 | `lib/utils/constants.dart:5-11, 29-47, 62-65, 206-222` |
| 导航壳（底栏/侧栏） | `lib/pages/menu/menu.dart:99-221`；`lib/pages/router.dart:25-30` |
| 路由总表 | `lib/pages/index_module.dart:41-124`；`lib/pages/settings/settings_module.dart:29-104`；`lib/pages/plugin_editor/plugin_module.dart:10-49` |
| 首页 / 时间表 / 追番 / 我的 | `lib/pages/popular/popular_page.dart`；`lib/pages/timeline/timeline_page.dart` + `timeline_week_selector.dart`；`lib/pages/collect/collect_library_view.dart` + `collect_library_card.dart`；`lib/pages/my/my_space_view.dart` |
| 详情页 / 头卡 | `lib/pages/info/info_page.dart`；`lib/bean/card/bangumi_info_card.dart` |
| 播放页 / 选集 / 控制层 | `lib/pages/video/video_page_layout.dart`、`video_side_panel.dart`、`episode_selection_panel.dart`；`lib/pages/player/player_item_panel.dart`、`player_progress_bar.dart` |
| 规则管理 / 编辑器 | `lib/pages/plugin_editor/plugin_view_page.dart`、`plugin_editor_page.dart`、`rule_management_widgets.dart`；`lib/bean/card/rule_card.dart` |
| 通用组件（动效/徽章/按钮/分段列表/面板） | `lib/bean/widget/expressive_motion.dart`、`state_presentation.dart`、`connected_button_group.dart`、`split_list_row.dart`、`tonal_card.dart`、`empty_state_widget.dart`；`lib/bean/dialog/adaptive_bottom_sheet.dart`、`material_bottom_sheet.dart` |
| 目录结构说明 | `static/doc/STRUCTURE.md:1-109` |
| 美术资源声明 | `README.md:160-166` |

### 5.3 未找到 / 未确认
- **具体主色 hex**：除种子（`Colors.green #4CAF50`、紫罗兰 `#6750a4` 等）外，源码没有硬编码的 primary/surface 等最终色值，全部由 M3 色调算法运行时生成；若原型需要精确 hex，需运行应用取色。
- **完整动画曲线表**：侧栏 `SidePanelTransition.duration`、时间表选项面板内部细节（`timeline_options.dart` 仅粗读）未逐一核对。
- **img_2 / img_3 截图内容**：文件过大未能直接目视，仅以源码为准。
- **`info_tabview.dart`**：本次抓取返回空，详情页各 Tab 内部视觉未展开（Tab 名称与顺序取自 `info_page.dart:47-53`）。
