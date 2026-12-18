# FreeTV 旧代码与改名影响盘点（issue #43）

> 盘点对象：`C:/Users/shiro/Documents/github/FreeTV`，`main` @ `9d69906`，工作区干净，只读调研未改动仓库。
> 仓内落盘目标：`docs/research/freetv-inventory.md`（本轮只写入临时输出，未改仓库）。
> 文中路径若无前缀均为 `app/src/main/java/com/github/shirorikka/freetv/` 下的相对路径（测试同理去掉 `app/src/test/java/com/github/shirorikka/freetv/`）。

## 结论先行

1. **代码量**：主代码 74 个 `.kt`、12,835 行；JVM 单测 65 个 `.kt`（63 个测试类 + 2 个测试夹具）、14,579 行、**632 个 `@Test`**；`androidTest` 仅 1 个脚手架测试（1 个 `@Test`）。单测行数超过主代码，测试资产是本次决策里最大的一块沉没成本。
2. **旧 CMS 模型约占主代码 1/3**：`data/config`（8）、`data/source`（7）、`data/search`（4）、`data/detail`（2）共 **21 个文件**纯旧模型；另有 `ui/config`、`ui/detail`、`ui/search`、`FavoriteMapping` 与 4 个屏幕文件强耦合。
3. **可保留能力**：`data/cast`（5）+ `ui/cast`（2）、`ui/player`（6）、`data/user`（9）、`ui/history`（3）、`ui/settings`（4）、`ui/theme`（3）、`ui/components`（3）、`ui/navigation`（2）与 `ui/screens` 中播放/收藏/我的三屏。其中 **`data/cast` 对旧模型零依赖**（只吃 `url: String` / `title: String?`），投屏层几乎可原样保留。
4. **重要事实纠偏**：票面提到的「收藏/播放记录 Room」**与代码不符**——仓库**没有任何 Room 代码**（全仓 `@Entity/@Dao/@Database/RoomDatabase` 命中 0），`data/user` 全部是 **SharedPreferences + kotlinx.serialization JSON**（`SharedPrefsUserDataStore.kt`）。`app/build.gradle.kts:56-57` 声明的 `room-runtime` / `room-ktx` 是未使用的死依赖。
5. **改名命中规模**：`git grep -i freetv` 命中 **152 个受版本控制的文件 / 604 行**，其中 140 行是 `package com.github.shirorikka.freetv`（覆盖全部 74+65+1 个 `.kt`），389 行是 `import com.github.shirorikka.freetv...`，其余 75 行为构建脚本、Manifest、资源、主题/类名、持久化标识、CI 与文档。改名是机械可做的，**真正有风险的是 4 个持久化/发布标识**（`applicationId`、SharedPreferences 文件名 `freetv_config`/`freetv_user`、发布资产名与滚动 Release tag、CI keystore 缓存 key）。
6. **文档基座存在且偏旧**：`GLOSSARY.md`（92 行，22 个术语，其中 15 个以上绑定 CMS 语境）、`docs/adr/` 4 篇（0001 推荐 CMS 配置 URL、0002 投屏双模式、0003 UPnPCast、0004 搜索分页/聚合/封面回退）、`AGENTS.md`（还写着「currently at the generated-project scaffold stage」，明显过时）、`docs/agents/` 3 篇流程文档；**没有 README**，也**没有 `docs/research/`**。

---

## 1. 仓库总览（按领域归类）

### 1.1 旧 CMS 模型（迁移到规则模型时的主要替换/删除对象）

| 子包 | 文件 | 行数 | 职责（一句话） | 关键公共类型 |
|---|---|---:|---|---|
| `data/config` | `SourceConfig.kt` | 28 | 播放源模型：`PlaySource(name, api, detail)`、`SourceConfig(sources, cacheTimeSeconds)`、`SourceConfigException` | `PlaySource`、`SourceConfig` |
| | `SourceConfigParser.kt` | 54 | 解析 CMS 订阅 JSON：`{cache_time, api_site:{key:{name,api,detail}}}` | `SourceConfigParser.parse` |
| | `SourceConfigRepository.kt` | 76 | 配置生命周期：冷启动按 `cache_time` 取缓存/拉取、手动刷新、失败回退旧缓存 | `ConfigLoadResult`、`load/refresh/currentUrl/setUrl` |
| | `ConfigStore.kt` / `SharedPrefsConfigStore.kt` / `InMemoryConfigStore.kt` | 18/40/20 | 上次成功配置原文 + 自定义 URL 的持久化边界（SharedPreferences / 内存） | `CachedConfig`、`ConfigStore` |
| | `RecommendedConfig.kt` | 9 | 硬编码推荐配置 URL（ADR-0001）：`gh-proxy.org/.../hafrey1/LunaTV-config/.../jin18.json` | `RecommendedConfig.DEFAULT_URL` |
| | `SourcePreferences.kt` | 76 | 播放源启用/排序纯函数（读写 `UserData.enabledBySourceApi/sourceOrder`，按 `api` 键） | `SourcePreferences.*` |
| `data/source` | `SourceApi.kt` | 15 | 网络 seam：`suspend fun fetch(url): String` | `SourceApi` |
| | `OkHttpSourceApi.kt` | 69 | 生产实现：OkHttp enqueue + 取消联动 + 浏览器 UA / `Accept: application/json` | `OkHttpSourceApi` |
| | `ScriptedSourceApi.kt` | 38 | 测试用脚本化 fake（记录 URL、并发数、延迟、失败） | `ScriptedSourceApi` |
| | `CmsUrls.kt` | 70 | CMS URL 构造：`ac=videolist&wd=&pg=`、旧 `wd=` 回退、`?url=` 打包代理源、浏览器 UA 常量 | `CmsUrls.build/search/legacySearch` |
| | `CoverUrl.kt` | 69 | `vod_pic` → 绝对 http(s) 地址规整（相对路径按源 origin 补全） | `CoverUrl.normalize` |
| | `ImageRequestHeaders.kt` | 50 | Coil 图片请求头：浏览器 UA + 图片 Accept + 豆瓣图床 Referer | `ImageRequestHeaders`、`ImageHeadersInterceptor` |
| | `HttpStatusException.kt` | 15 | 非 2xx 响应异常（继承 `IOException`） | `HttpStatusException` |
| `data/search` | `SearchModels.kt` | 98 | 旧搜索数据类：`SearchMovie(title, posterUrl, vodId, year, remarks, episodeCount)`、失败原因枚举、`SourceSearchResult`、`SearchAggregate` | `SearchMovie`、`SourceFailureReason`、`SearchAggregate` |
| | `SearchRepository.kt` | 399 | 并发查所有播放源、多页合并（≤3 页）、成功页 10 分钟缓存（≤500）、主/旧契约回退、单源重试 `querySource` | `SearchRepository.search/querySource` |
| | `SearchAggregation.kt` | 293 | 跨源聚合：`normalizeTitle/normalizeYear/aggregationKey`、`aggregate`、`AggregatedSource/MovieSourceCandidate/MovieOpenTarget/AggregatedMovie`（含默认源、封面候选、`openTarget`） | 聚合卡片全模型 |
| | `SearchRelevance.kt` | 154 | 关键词相关性排序/精确匹配过滤纯函数 | `SearchRelevance` |
| `data/detail` | `DetailRepository.kt` | 177 | 拉影片详情：`ac=videolist&ids=` 主请求 + `ac=detail&ids=` 回退、校验 `vod_id`、解析 `vod_play_url/vod_play_from`、剥 HTML 简介 | `MovieDetail`、`fetchDetail`、`DetailFetchException` |
| | `PlayLines.kt` | 182 | CMS 播放地址解析为「线路 → 集」两级：`Episode(name,url)`、`PlayLine(name,episodes)`、`parsePlayLines`（兼容 `$$$`/`###`/内嵌线路名/裸 URL） | `Episode`、`PlayLine`、`parsePlayLines` |

小计：**21 个文件**（`data/config` 8、`data/source` 7、`data/search` 4、`data/detail` 2）。

### 1.2 要保留的能力

| 子包 | 文件 | 行数 | 职责（一句话） | 是否依赖旧模型 |
|---|---|---:|---|---|
| `data/cast` | `DlnaCastApi.kt` | 46 | 投屏领域 seam：`CastDevice(id,name,address,isTv)`、`discover/cast(device,url,title)/stop` | **否**（纯 String） |
| | `UpnpDlnaCastApi.kt` | 68 | UPnPCast 生产实现（懒初始化、`shutdown`） | 否 |
| | `RelayProxy.kt` | 25 | 中转代理 seam：`proxyUrlFor(mediaUrl): String?`、`stop()` | 否 |
| | `LocalRelayProxy.kt` | 531 | 本机 HTTP 代理：随机端口+token 白名单、m3u8 重写、Referer/UA 绕过防盗链、前台服务保活、进程单例 | 否 |
| | `RelayCastService.kt` | 63 | 中转期间 `dataSync` 前台服务 + 通知渠道 | 否 |
| `ui/cast` | `CastController.kt` | 175 | 投屏状态持有者，调用 `DlnaCastApi`/`RelayProxy`，`onMediaChanged(mediaUrl,title)` 接收播放页喂入的地址 | 否（入口只有 String url/title） |
| | `CastLogic.kt` | 207 | 纯状态机：`CastMode(Direct/Relay)`、`ActiveCast`、`CastUiState(mediaUrl,title,needsRecast…)`、`CastLogic` | 否 |
| `ui/player` | `PlayerController.kt` | 799 | 播放页状态持有者 + 控制层动作 + 续播/记录写盘 + 通知投屏 + 驱动 ExoPlayer | **是**（见 §2） |
| | `PlayerLogic.kt` | 475 | 纯播放状态机：`PlayerUiState(lines: List<PlayLine>…)`、失败/重试切线路、自动下一集、投屏共存 | **是**（`PlayLine/Episode`） |
| | `PlayerGestureLogic.kt` | 121 | 亮度/音量/进度手势纯计算 | 否 |
| | `PlaybackMovieInfo.kt` | 34 | 播放记录唯一键 `(sourceApi, vodId)` + 展示快照（title/posterUrl/year/remarks） | **是**（键语义） |
| | `PlaybackUrls.kt` | 35 | `/play/<id>` → `/play/<id>/index.m3u8` 的地址兜底（针对旧采集站形态） | 弱（旧 CMS URL 形态） |
| | `PlaybackResumeController.kt` | 95 | 把一条 `PlayRecord` 校验并还原为一次播放启动（需重新拉详情核对线路/集下标） | **是**（`PlaySource/MovieDetail/PlayLine/PlayRecord`） |
| `data/user` | `Favorite.kt` | 83 | `FavoriteKey(sourceApi, vodId)`、`Favorite`、宽容反序列化器 | 否（但键语义=旧模型） |
| | `PlayRecord.kt` | 108 | 播放记录（唯一键 `sourceApi+vodId`、lineIndex/lineName/episodeIndex/episodeName/positionMs/durationMs/completed/updatedAtMillis）、清洗、上限 500 | 否（键与线路/集语义=旧模型） |
| | `PlayProgress.kt` | 185 | 续播纯逻辑：`PlaybackPosition`、完成阈值 95%/10s、5s 节流、`progressRecord/resetRecord/withRecord` | 否 |
| | `SearchHistory.kt` | 74 | 搜索历史条目与规整（复用 `SearchAggregation.normalizeTitle`） | 间接（借旧标题规整函数） |
| | `ThemeMode.kt` | 11 | 主题枚举 `System/Light/Dark` | 否 |
| | `UserData.kt` | 144 | 单份用户数据快照（主题、倍速、精确匹配、源启用/排序、自动下一集、收藏、搜索历史、播放记录）+ `sanitized()` | 部分（`enabledBySourceApi/sourceOrder`、`exactMatchEnabled`） |
| | `UserDataStore.kt` / `SharedPrefsUserDataStore.kt` / `InMemoryUserDataStore.kt` | 20/61/23 | `read()` / `update{}` 读改写边界；SharedPreferences JSON（key `user_data_json`，prefs 文件 `freetv_user`） | 否 |
| `ui/history` | `PlayHistoryController.kt` | 153 | 历史列表读取/删除/清空（读 `UserData.playRecords`） | 只依赖 `PlayRecord` |
| | `ContinueWatchingController.kt` | 149 | 搜索首屏「继续观看」：筛选 + 复用 `PlaybackResumeController` | 依赖 `PlayRecord`/`PlayLine` |
| | `PlayHistoryFormatting.kt` | 51 | 历史列表格式化纯函数（`historyKey`、线路/集名回退、进度比例、时间文案） | 只依赖 `PlayRecord` |
| `ui/favorites` | `FavoritesController.kt` | 177 | 收藏状态持有者（按 `FavoriteKey` 增删、与 `UserData.favorites` 同步） | 否（键语义=旧模型） |
| | `FavoriteMapping.kt` | 40 | 从聚合条目 / 详情构造收藏草稿、按 `PlaySource.api` 解析来源 | **是**（`AggregatedSource/PlaySource/MovieDetail`） |
| `ui/settings` | `SettingsController.kt` | 88 | 主题偏好持久化 + 清缓存反馈 | 否 |
| | `AppInfo.kt` / `ImageCacheCleaner.kt` / `CoilImageCacheCleaner.kt` | 28/6/20 | 应用信息读取（PackageManager）、缓存清理 seam 与 Coil 实现 | 否 |
| `ui/theme` | `Theme.kt` / `Color.kt` / `Type.kt` | 109/64/88 | Material 3 品牌绿主题（`FreeTVTheme`、`FreeTVLightColorScheme`、`FreeTVDarkColorScheme`、`FreeTvShapes`、`BrandGreen=#22C55E`） | 否（仅枚举 `ThemeMode`） |
| `ui/components` | `PosterImage.kt` / `PosterFallback.kt` / `FavoriteToggleButton.kt` | 94/79/61 | 封面加载+失败回退+延迟重试、心跳收藏按钮 | 否 |
| `ui/navigation` | `Destinations.kt` / `FreeTvNavHost.kt` | 51/330 | 底栏 3 Tab（搜索/收藏/我的）+ 二级路由 `detail/{sourceApi}/{vodId}`、`player`；手工对象图装配 | **部分**（路由参数 `sourceApi/vodId`、`PlayLine`/`PlaybackMovieInfo` 回调） |
| 根 | `FreeTvApplication.kt` / `MainActivity.kt` | 23/150 | Coil 图片头拦截器；`MainActivity` 手工创建全部控制器（无 DI）、生命周期管理投屏库/代理 | 装配层涉及全部 |

### 1.3 与旧模型强耦合、需随新模型改造的 UI 层

| 子包 | 文件 | 行数 | 耦合点 |
|---|---|---:|---|
| `ui/search` | `SearchController.kt` | 367 | `SearchRepository`、`SearchAggregation`、`SearchRelevance`、`AggregatedMovie`、`PlaySource`、`SearchHistory` |
| | `SearchConfigStatus.kt` | 34 | 依赖 `ConfigUiState`（旧配置加载状态） |
| `ui/detail` | `DetailController.kt` | 294 | `DetailRepository`、`PlaySource`、`MovieDetail`、`PlayLine`、`MovieSourceCandidate`、详情缓存键 `source.api + vodId` |
| | `DetailPresentation.kt` | 66 | `EpisodeRange` 分页、`detailMetadata`、`DetailScreenPhase`（相对通用） |
| `ui/config` | `ConfigController.kt` | 79 | `SourceConfigRepository`、`SourceConfig` |
| | `SourceSettingsController.kt` | 183 | `PlaySource`、`SourcePreferences`、`UserData` 源启用/排序 |
| `ui/screens` | `SearchScreen.kt` | 1136 | `AggregatedMovie/MovieOpenTarget/SourceSearchResult/SourceFailureReason/PlaySource` + 继续观看 + 收藏按钮 |
| | `DetailScreen.kt` | 770 | `MovieDetail/PlayLine/Episode`、`DetailUiState`、`onPlayEpisode(lines, lineIndex, episodeIndex)` |
| | `ConfigSourceSection.kt` | 264 | `ConfigController/SourceSettingsController` 的播放源配置区 |
| | `FavoritesScreen.kt` | 565 | 收藏分段（`Favorite`、`PlaySource`）+ 历史分段（`PlayRecord`） |
| | `MineScreen.kt` | 212 | `ConfigController`/`SourceSettingsController`/`SettingsController`/`AppInfo`（通用壳） |
| | `PlayerScreen.kt` | 1771 | ExoPlayer 创建（`:148`）、`PlayerController`、`CastController`、CastPanel/CastStatusBar |

> `ui/screens` 6 个文件合计 4,618 行，占主代码 36%，是重构时的体量与风险最大区。

---

## 2. 投屏（cast）与播放器（media3）的旧模型依赖点

### 2.1 `data/cast` / `ui/cast`：旧模型零依赖，只需保住「供流入口」

- `DlnaCastApi.cast(device: CastDevice, url: String, title: String?)`（`data/cast/DlnaCastApi.kt:42`）、`RelayProxy.proxyUrlFor(mediaUrl: String)`（`data/cast/RelayProxy.kt:21`）只接受**字符串地址**，不 import `PlaySource/PlayLine/Episode/vodId` 等任何旧类型。
- `LocalRelayProxy` 只做 HLS/分片透传与 Referer/UA 改写（`data/cast/LocalRelayProxy.kt`），其 `allowed` 白名单由传入的 `mediaUrl` 起始；不解析来源模型。
- `RelayCastService` 只读 `R.string.relay_*` 与 `R.drawable.ic_launcher_foreground`（与改名/资源相关，与旧模型无关）。
- **真正的耦合在播放器侧的供流点**：
  - `PlayerController.loadCurrent()` 取 `_state.value.currentEpisode?.url` 并过 `PlaybackUrls::resolve`（`ui/player/PlayerController.kt:756-780`）。
  - `PlayerController.notifyCastMedia()` 把 `currentEpisode?.url` 与 `castTitle()`（`"集名 · 线路名"`，`PlayerController.kt:786-798`）喂给 `CastController.onMediaChanged(mediaUrl, title)`（`ui/cast/CastController.kt:44-46`）。
  - `CastUiState.needsRecast` 以 `mediaUrl != active.sourceUrl` 判断换线路（`ui/cast/CastLogic.kt:75`），`CastController.castTo` 用 `_state.value.mediaUrl` 投出（`ui/cast/CastController.kt:79-81`）。
  - `MainActivity` 装配：`UpnpDlnaCastApi(this)` 随 Activity 创建/`onDestroy` 释放；`LocalRelayProxy.shared(applicationContext)` 进程单例，`isFinishing` 时才 `stop()`（`MainActivity.kt:95`、`:99`；`onDestroy` `:140-148`）；`AndroidManifest.xml:42-45` 声明 `RelayCastService`（`foregroundServiceType="dataSync"`），并声明组播/前台服务/通知权限（`AndroidManifest.xml:5-15`）。
- **迁移规则模型时的改法**：新的规则引擎只要能在「当前选中线路/集」上给出一个可播 URL 与展示标题（集名、线路名），`CastController` 及以下全部不动。建议在新模型侧定义 `PlayableMedia(url: String, title: String?)`（或等价 resolver），替换 `currentEpisode?.url` 与 `castTitle()` 两处取值即可。`PlaybackUrls.resolve` 的 `/play/<id>` 补 `/index.m3u8` 是旧采集站形态假设，应归入旧媒体地址解析层，由规则/新解析器决定是否保留。

### 2.2 播放器（media3）：直接依赖的旧类型/字段

| 旧类型 / 字段 | 定义位置 | 在播放器/续播/投屏中的使用点 |
|---|---|---|
| `PlayLine(name, episodes)`、`Episode(name, url)` | `data/detail/PlayLines.kt:4-18` | `PlayerUiState.lines: List<PlayLine>`（`PlayerLogic.kt:36`）、`currentLine/currentEpisode`（`:58-60` 调 `PlayLine.episodeAt`）、`PlayerLogic` 全部状态机（`PlayerLogic.kt:3-4` 导入）、`PlayerController.start(lines, lineIndex, episodeIndex, movie)`（`PlayerController.kt:150-155`）、`PlayerController` 中 `state.lines.getOrNull(...)`/`episodeAt`（`:592-604`）、`DetailScreen → NavHost → PlayerController` 的 `onPlayEpisode(lines, lineIndex, episodeIndex)` 链（`ui/navigation/FreeTvNavHost.kt:110-113,264-284`、`ui/screens/DetailScreen.kt:112`）、`PlaybackResumeController.resume(... onStart: (lines: List<PlayLine>, ...))`（`ui/player/PlaybackResumeController.kt:14-15,68-115`） |
| `Episode.url`（stream URL） | `data/detail/PlayLines.kt:5` | `PlayerController.loadCurrent()` 构造 `MediaItem.setUri(url).setMediaId(url)`（`PlayerController.kt:758-777`）；`notifyCastMedia()` 投屏地址来源（`:786-791`） |
| `PlayLine.name` / `Episode.name` | 同上 | 电视端标题 `castTitle()`（`PlayerController.kt:793-798`）、播放记录 `lineName/episodeName`（`PlaybackPosition`，`:594-605`） |
| `PlaybackMovieInfo(sourceApi, vodId, title, posterUrl, year, remarks)` | `ui/player/PlaybackMovieInfo.kt` | `PlayerController.start(..., movie)` → `movieInfo`（`PlayerController.kt:84,174`）；唯一键 `(sourceApi, vodId)` 决定播放记录的读写与续播查找（`:587-606,682-687`）；在 `FreeTvNavHost.kt:271-282` 由详情页 `selectedSource.api` + `selectedVodId` 构造 |
| `PlayRecord`（全部字段） | `data/user/PlayRecord.kt:35-59` | 续播查询 `PlayProgress.findRecord(resumeRecords, sourceApi, vodId)`、`progressRecord` 写回 `UserData.playRecords`（`PlayerController.kt:636-697`）；`PlaybackResumeController` 按 `lineIndex/episodeIndex` 校验详情（`PlaybackResumeController.kt:76-115`） |
| `PlaybackPosition` | `data/user/PlayProgress.kt:15-28` | `PlayerController.currentPlaybackPosition()`（`PlayerController.kt:587-606`）把 `PlayLine/Episode/PlaybackMovieInfo` 拍平为记录定位 |
| `UserData`（`playerSpeed`、`autoNextEpisode`、`playRecords`） | `data/user/UserData.kt` | 倍速/自动下一集/记录读写（`PlayerController.kt:699-732,680-685`）；`PlayerLogic.kt:5` 直接引用 `UserData.DEFAULT_*`/`PLAYER_SPEED_OPTIONS` |
| `PlaySource`、`MovieDetail` | `data/config/SourceConfig.kt`、`data/detail/DetailRepository.kt` | `PlaybackResumeController` 按 `PlaySource.api` 匹配记录、重新 `fetchDetail(source, vodId)` 核对线路/集是否存在（`PlaybackResumeController.kt:3-6,80-97`）；`ContinueWatchingController` 透传 `PlaySource` 列表 |
| `formatPlaybackClock` | `ui/history/PlayHistoryFormatting.kt` | `PlayerLogic.kt:6` 依赖（通用，改包名时随动） |

**迁移到规则模型时几乎必须改的接口/数据类清单**（按改动量排序）：

1. `Episode` / `PlayLine`（`data/detail/PlayLines.kt`）→ 新模型的「可播条目 / 剧集 / 播放源」结构，或提供到这两个类型的适配层；影响 `PlayerUiState`、`PlayerLogic`、`PlayerController`、`PlaybackResumeController`、`DetailScreen`、`NavHost` 及 159 个 player 单测夹具。
2. `PlaybackMovieInfo` 与 `PlayRecord` 的 `(sourceApi, vodId)` 唯一键 → 新模型的条目身份（例如 `ruleId + itemId` 或 `sourceKey + vodId`）；影响 `data/user` 的 JSON 兼容（旧字段不可直接改名，`UserData.kt` KDoc 明确「已有字段不要改名」）、`Favorite`/`FavoriteKey`、`PlayHistoryFormatting.historyKey()`、`Destinations` 路由参数 `sourceApi/vodId`。
3. `PlaybackResumeController` 的 `fetchDetail: suspend (PlaySource, String) -> MovieDetail` 与 `lineIndex/episodeIndex` 校验 → 改为新模型的详情/线路解析函数；`ResumeResult` 枚举可保留。
4. `PlayerController.start(lines, lineIndex, episodeIndex, movie)` 与 `notifyCastMedia()` 的 URL 取值 → 改为新模型 resolver 输出（URL + 标题）；`CastController`/`DlnaCastApi`/`RelayProxy` 无需改。
5. `PlaybackUrls.resolve`（`/play/<id>` 补 `index.m3u8`）归入旧 CMS 地址解析，随 `PlayLines` 一起决定去留。
6. 路由：`SecondaryDestination.Detail = "detail/{sourceApi}/{vodId}"` 与 `ARG_SOURCE_API/ARG_VOD_ID`（`ui/navigation/Destinations.kt:34-39`）是旧身份模型在导航层的投影。

**无需改的**：`data/cast/UpnpDlnaCastApi.kt`、`LocalRelayProxy.kt`、`RelayProxy.kt`、`RelayCastService.kt`、`DlnaCastApi.kt`、`ui/cast/CastLogic.kt`、`ui/player/PlayerGestureLogic.kt`、`data/user/PlayProgress.kt` 的完成阈值/节流算法（只是入参类型随身份键调整）。

---

## 3. 改名影响面

### 3.1 命中规模与形态

命令：`git grep -i -l freetv`（仅受版本控制文件，排除 `.gradle/build/.idea` 等未跟踪产物）。

| 指标 | 数值 |
|---|---:|
| 命中文件数 | **152**（其中 `.kt` 140 个、其余 12 个为构建/资源/文例/CI） |
| 命中总行数 | **604** |
| 大小写形态（按行） | `freetv` 559 行、`FreeTV` 40 行、`FreeTv` 7 行；`FREETV` / `Free Tv` 0 行 |
| `package com.github.shirorikka.freetv` 行 | **140**（74 main + 65 test + 1 androidTest，无一遗漏） |
| `import com.github.shirorikka.freetv...` 行 | **389**（含 `import com.github.shirorikka.freetv.R` 2 处） |
| 其余行 | **75**（类名/主题/资源/持久化标识/构建/CI/文档/KDoc 全限定引用/测试字符串字面量） |
| 含 `com.github.shirorikka.freetv` 的行（任意位置） | 554 |

### 3.2 按类别列出全部非 package/import 命中（75 行中可归类部分）

| 类别 | 位置（文件:行） | 内容 | 改名风险/备注 |
|---|---|---|---|
| **构建：namespace / applicationId** | `app/build.gradle.kts:8`、`:14` | `com.github.shirorikka.freetv` | **高风险**：`applicationId` 变更是换包，已安装设备无法覆盖升级，SharedPreferences 目录也随包隔离；需决定「换包重装」还是保留 applicationId |
| **构建：rootProject** | `settings.gradle.kts:29` | `rootProject.name = "FreeTV"` | 影响 APK/产物路径与 IDE 模块名，低风险 |
| **构建：Manifest** | `app/src/main/AndroidManifest.xml:19,27,34` | `.FreeTvApplication`、`@style/Theme.FreeTV` ×2 | 随类名/主题名同步 |
| **构建：主题资源** | `app/src/main/res/values/themes.xml:4`、`values-night/themes.xml:4` | `<style name="Theme.FreeTV">` | 两处必须同改；否则启动主题找不到 |
| **构建：应用名** | `app/src/main/res/values/strings.xml:2` | `<string name="app_name">FreeTV</string>` | 用户可见名；177 条字符串中唯一含品牌名的一条 |
| **应用类名** | `FreeTvApplication.kt:13`；`MainActivity.kt:121-122` | `class FreeTvApplication`；`FreeTVTheme(...)`、`FreeTvNavHost(...)` | 机械改 |
| **UI 类名/符号** | `ui/navigation/FreeTvNavHost.kt:61`；`ui/theme/Theme.kt:14,46,78,92,97,99`；`ui/theme/Color.kt:5`（注释） | `FreeTvNavHost`、`FreeTVLightColorScheme`、`FreeTVDarkColorScheme`、`FreeTvShapes`、`FreeTVTheme`、注释「FreeTV 品牌主色」 | 主题还有品牌色语义（`BrandGreen = #22C55E`），是否换品牌色是设计决策而非改名 |
| **测试引用 FreeTV 符号** | `ThemeTest.kt:13,22,27,32-33,38-41,46-47`（14 行）；各测试 `com.github.shirorikka.freetv.*` import | 断言配色契约、引用 FQ 类型 | 随改名机械改；`ThemeTest` 还锁定了 #22C55E 品牌色 |
| **持久化标识（SharedPreferences 文件名）** | `MainActivity.kt:49`、`:61` | `getSharedPreferences("freetv_config", ...)`、`getSharedPreferences("freetv_user", ...)` | **高风险**：若随改名改字符串，老用户的配置缓存、自定义 URL、主题/收藏/播放记录全部读不到；建议保留旧文件名或写迁移 |
| **运行时线程名** | `data/cast/LocalRelayProxy.kt:180` | `Thread(runnable, "freetv-relay")` | 仅调试可见，低风险 |
| **测试断言包名字面量** | `androidTest/.../ExampleInstrumentedTest.kt:22` | `assertEquals("com.github.shirorikka.freetv", appContext.packageName)` | 改 applicationId 后必须同步，否则 androidTest 失败（当前 CI 不跑 androidTest） |
| **KDoc 全限定引用** | `data/source/HttpStatusException.kt:10`；`ui/cast/CastController.kt:24`；`ui/cast/CastLogic.kt:82-83`；`ui/history/ContinueWatchingController.kt:101`；`ui/history/PlayHistoryController.kt:20`；`ui/player/PlayerController.kt:784`；测试 `data/search/SearchMovieParsingTest.kt:21`、`data/search/SearchRepositoryTest.kt:20` | `[com.github.shirorikka.freetv....]` 文档链接 | 不改成新包名会成为失效链接；批量替换时一并处理 |
| **测试内全限定类型** | `ui/config/SourceSettingsControllerTest.kt:326-341`（6 行）；`ui/player/PlayerControlLogicTest.kt:183-189`（4 行）；`ui/search/SearchControllerSearchHistoryTest.kt:272,283` | `com.github.shirorikka.freetv.data.config.PlaySource(...)` 等 | 这些测试若随旧模型删除则无需改；若保留需改 |
| **CI workflow** | `.github/workflows/android-release.yml:50,69,80,81,86,87,101,105,110,113`（10 行） | cache key `freetv-android-debug-keystore-v1`；资产 `FreeTV-debug.apk`；artifact `FreeTV-debug-apk-${{ github.run_number }}`；Release 名/正文「FreeTV 开发版」；滚动 tag `latest-build`（不含 freetv） | 改 cache key 会丢 debug keystore 缓存（需重建，可接受）；改资产名会使旧下载链接失效；`latest-build` tag 与仓库名无关，无需改 |
| **文档** | `AGENTS.md:7,8,14`；`GLOSSARY.md:1`；`docs/adr/0004-...md:3,9`；`docs/agents/issue-tracker.md:7`；`docs/agents/triage-labels.md:19` | 标题、包名说明、`ShiroRikka/FreeTV` 链接 | 若 GitHub 仓库本身改名，`ShiroRikka/FreeTV` 链接与 `docs/agents/*` 都要同步 |

### 3.3 目录 / 包名映射（假设新包根为 `com.github.shirorikka.takanashi`）

`app/src/main/java/com/github/shirorikka/freetv` → `app/src/main/java/com/github/shirorikka/takanashi`（若沿用现有 Java 源码根，Gradle 不强制目录与包一致，但建议同步移动）；测试镜像同理：

| 旧路径（相对 `app/src/{main,test}/java/com/github/shirorikka/freetv/`） | 新路径（相对 `.../com/github/shirorikka/takanashi/`） | 文件数（main / test） |
|---|---|---|
| `freeTv` 根（`FreeTvApplication.kt`、`MainActivity.kt`；test `ExampleUnitTest.kt`） | 根 | 2 / 1 |
| `data/cast/` | `data/cast/`（或新架构下 `feature/cast/`） | 5 / 0 |
| `data/config/` | 随旧模型删除或替换 | 8 / 3 |
| `data/detail/` | 随旧模型删除或替换 | 2 / 2 |
| `data/search/` | 随旧模型删除或替换 | 4 / 7 |
| `data/source/` | 随旧模型删除或替换（`SourceApi/OkHttpSourceApi/HttpStatusException` 可迁为通用网络层） | 7 / 5 |
| `data/user/` | `data/user/` | 9 / 13 |
| `ui/cast/` | `ui/cast/` | 2 / 2 |
| `ui/components/` | `ui/components/` | 3 / 1 |
| `ui/config/` | `ui/config/`（接新规则配置） | 2 / 1 |
| `ui/detail/` | `ui/detail/` | 2 / 4 |
| `ui/favorites/` | `ui/favorites/` | 2 / 2 |
| `ui/history/` | `ui/history/` | 3 / 4 |
| `ui/navigation/` | `ui/navigation/` | 2 / 1 |
| `ui/player/` | `ui/player/` | 6 / 10 |
| `ui/screens/` | `ui/screens/` | 6 / 0 |
| `ui/search/` | `ui/search/` | 2 / 7 |
| `ui/settings/` | `ui/settings/` | 4 / 1 |
| `ui/theme/` | `ui/theme/` | 3 / 1 |
| `androidTest/.../freetv/`（`ExampleInstrumentedTest.kt`） | `androidTest/.../takanashi/` | 1 / — |

同名同步项：`app/build.gradle.kts` 的 `namespace`/`applicationId`、`settings.gradle.kts` 的 `rootProject.name`、`AndroidManifest.xml` 的 `.FreeTvApplication` 与 `@style/Theme.FreeTV`、两份 `themes.xml`、`strings.xml` 的 `app_name`、`MainActivity.kt` 的 `FreeTVTheme`/`FreeTvNavHost`、`Theme.kt` 的 4 个 `FreeTV*`/`FreeTv*` 符号、`FreeTvNavHost.kt` 文件名与函数名、`FreeTvApplication.kt` 文件名与类名、CI 里 3 处 `FreeTV-debug.apk` 相关资源名与 2 处 cache key。

改名可机械化的边界：**`package`/`import`/`R` 引用/文件移动**（529 行）可脚本批量；**需要人工决策的 5 项**：`applicationId`（换包代价）、prefs 文件名（数据迁移）、`rootProject.name` 与 Release 资产名、品牌色是否随品牌名更换、GitHub 仓库是否改名（影响 `gh` 仓库标识与文档链接）。

---

## 4. 文档基座（ADR / GLOSSARY / AGENTS / README）摘要与「被新方向推翻」清单

### 4.1 现状清单

| 文件 | 行数 | 内容要点 |
|---|---:|---|
| `docs/adr/0001-no-bundled-sources-hardcoded-recommend-url.md` | 12 | **决策**：不内置任何播放源，只把推荐**配置 URL**（指向 GitHub 上的公开 CMS 配置 JSON，经 gh-proxy 加速）硬编码为默认值，用户可改。后果：首启可用性依赖代理与仓库存活，失败回退缓存。 |
| `docs/adr/0002-dual-cast-modes-direct-and-relay.md` | 15 | **决策**：投屏同时做直投（DLNA 推流）与中转（本机代理仅转发播放流），用户投屏时自选。后果：中转时手机是流媒体链路一环（灭屏/杀后台/离网中断）；两模式共享选集/线路语义；代理与前台服务进程单例。 |
| `docs/adr/0003-dlna-control-point-library-upnpcast.md` | 17 | **决策**：直投的 DLNA 控制点用 UPnPCast（`com.github.yinnho:UPnPCast:v1.3.0`，JitPack，唯一非 google/mavenCentral 仓库）；`init/cleanup` 随 `MainActivity`，状态由 `CastController` 持有；库按 spec 不做自动化测试，只测 `DlnaCastApi` seam + `CastLogic`。 |
| `docs/adr/0004-search-paging-cache-year-merge-cover-fallback.md` | 23 | **决策**：搜索借鉴 MoonTVPlus 但只移植：每源最多 3 页按 `vod_id` 去重合并、成功页内存缓存 10 分钟（≤500 条，失败不缓存）、无年份条目并入有年份卡、封面多候选回退+2 秒重试、区分空结果源与疑似搜索不可用源；不照搬其 `.m3u8` 限定、不引入豆瓣/TMDB 或第三方图片代理；反对「同时支持脚本源/TVBox/Emby/OpenList」时写明「本次只处理标准 CMS `api_site` 源」。 |
| `AGENTS.md` | 27 | 项目=Android 单 `:app` 模块、`com.github.shirorikka.freetv`；自称「currently at the generated-project scaffold stage」（**与 12.8k 行主代码现状明显不符，已过时**）；Agent skills：GitHub Issues + `gh`、五个 triage 标签、领域文档单上下文（`GLOSSARY.md` + `docs/adr/`）；约定 `./gradlew test`、`local.properties` 不入库、优先沿用现有包/模块布局。 |
| `GLOSSARY.md` | 92 | 标题 `# FreeTV`；22 个术语（见下）。 |
| `docs/agents/domain.md` | 51 | 单上下文约定：读 `GLOSSARY.md` + `docs/adr/`；输出与 ADR 冲突要显式标注；缺失文件不报错。 |
| `docs/agents/issue-tracker.md` | 70 | GitHub Issues 操作规范（`gh` 命令、sub-issue/blocked-by 用法、wayfinder 操作、PR 不作为需求入口、本机 GitHub 网络绕过方案）。 |
| `docs/agents/triage-labels.md` | 20 | 五个标签映射：`needs-triage/needs-info/ready-for-agent/ready-for-human/wontfix`。 |
| `README*` | — | **不存在**（无任何 README 文件）。 |
| `docs/research/` | — | **不存在**（本文件即首篇，落盘后即为该目录首文件）。 |

### 4.2 `GLOSSARY.md` 术语清单与新旧归属

| 分组 | 术语（行号） | 新方向下判断 |
|---|---|---|
| 旧 CMS / 订阅模型 | **播放源**(L9-11，定义为 `api.php/provide/vod` 采集站)、**播放源配置**(L13-15，`api_site/cache_time` JSON)、**推荐配置 URL**(L17-18) | **必被推翻**：整套术语围绕「CMS 采集站 + 配置 JSON」；规则模型下需重命名/重定义或删除 |
| 旧 CMS 内容模型 | **线路**(L20-21，同一影片在一播放源上的地址组)、**影片**(L25-26，搜索返回条目含 vod 语义)、**集**(L28-30)、**影片详情**(L32-34，明确写 `ac=videolist&ids=` 与 `ac=detail&ids=` 回退契约) | **必被推翻/重写**：定义中直接写死 CMS 参数与校验规则 |
| 旧搜索/聚合 | **搜索结果**(L42-44)、**空结果源**(L46-47)、**疑似搜索不可用源**(L49-50)、**聚合卡片**(L52-54)、**封面候选**(L56-57) | **部分推翻**：`空结果源/疑似搜索不可用源` 绑定「按播放源并发查询」；聚合卡片键「规整片名+年份」与封面回退可作为 UX 概念保留，但「播放源」语义要换 |
| 旧播放失败语义 | **播放失败**(L36-37)、**重试并切换线路**(L39-40) | **需重审**：「不自动跨线路切换 / 一键切下一条线路 / 同名集」建立在 `PlayLine` 位置下标模型上 |
| 用户数据 | **收藏**(L61-63，唯一键 `(sourceApi, vodId)`)、**播放记录**(L65-67，唯一键 `(sourceApi, vodId)`、线路/集/位置/完成)、**继续观看**(L69-71)、**搜索历史**(L73-75) | **语义保留、键要改**：唯一键是旧身份模型，随 `PlaybackMovieInfo/PlayRecord` 迁移 |
| 投屏（保留） | **投屏**(L79-81)、**投屏设备**(L83-85)、**直投**(L87-89)、**中转投屏**(L91-93) | **基本可保留**：只依赖「电视直接拉流地址」；若规则模型仍产出可直接播放的 URL（含防盗链场景）则不推翻；若新模型全部走站内解析/加密流，则「直投受防盗链限制」的前提需复核（ADR-0002 同理） |

### 4.3 会被新方向推翻/需重写的旧决策（供文档重置决策引用）

| ADR | 是否被规则模型方向推翻 | 理由与需重写点 |
|---|---|---|
| `0001` 不内置源、硬编码推荐配置 URL | **前提被推翻，原则可保留** | 「不内置源内容、用户自带订阅」原则可沿用；但「推荐配置 URL 指向 CMS `api_site` JSON（LunaTV-config `jin18.json`）」与 `RecommendedConfig.DEFAULT_URL`、`SourceConfigParser` 的 schema 绑定；新方向若用规则订阅需重写 ADR 或标 Superseded |
| `0002` 直投+中转双模式 | **保留，但复核前提** | 决策不依赖 CMS 字段；但其动机「直投受采集站防盗链 403」源于旧源形态。中转代理实现（`LocalRelayProxy`）通用，直投直接复用 |
| `0003` UPnPCast | **保留** | 纯 DLNA 库选型，与数据模型无关；仅 JitPack 仓库与 `MainActivity` 生命周期绑定需随改名核对 |
| `0004` 搜索分页/缓存/年份合并/封面回退 | **主体被推翻** | 通篇基于 CMS `ac=videolist&wd=`、`vod_id`、`vod_pic`、28 个 CMS 源实测、MoonTVPlus 对比；其中「失败源可见可单源重试、空结果源单列、封面多候选回退、无年份并入」是 UX 结论，可迁移但要脱离 CMS 参数与 `api_site` 重写 |
| `AGENTS.md`「scaffold stage」 | **已失效** | 直接过时（当前 74 主文件/632 单测）；且写明「优先沿用已有包/模块布局」，改名/重构后需更新 |
| `GLOSSARY.md` 半数术语 | **需重置** | 见 §4.2；`docs/agents/domain.md` 要求输出使用 GLOSSARY 词汇，旧词汇会持续污染新设计讨论 |

---

## 5. 测试与构建配置概况

### 5.1 测试规模与分布

- JVM 单测：`app/src/test` **65 个 `.kt`**（63 个含 `@Test` 的类 + 夹具 `data/search/SearchControllerTestSupport.kt`、`data/user/FakeSharedPreferences.kt`），**632 个 `@Test`**，14,579 行。
- 仪器测试：`app/src/androidTest` **1 个文件 / 1 个 `@Test`**（`ExampleInstrumentedTest.kt`，断言 `packageName == com.github.shirorikka.freetv`，属脚手架）。CI **不运行** androidTest（无模拟器步骤）。
- 另有脚手架 `ExampleUnitTest.kt`（1 个 `@Test`，`2+2=4`）。

| 测试包 | 文件数（含夹具） | `@Test` 数 | 覆盖领域 | 旧模型迁移判断 |
|---|---:|---:|---|---|
| `data/config` | 3 | 18 | `SourceConfigParserTest` 5、`SourceConfigRepositoryTest` 7、`SourcePreferencesTest` 6 | **随旧模型废弃**（解析/缓存/CMS 配置 + `PlaySource` 启用排序） |
| `data/source` | 5 | 33 | `CmsUrlsTest` 9、`CoverUrlTest` 15、`ImageRequestHeadersTest` 4、`OkHttpSourceApiTest` 3、`SourceApiTest` 2 | `CmsUrls`/`CoverUrl` **废弃**（25）；`OkHttpSourceApiTest`/`SourceApiTest` 若保留通用 HTTP seam 可留（5）；`ImageRequestHeaders` 豆瓣 Referer 属旧图床，视新封面策略定（4） |
| `data/search` | 7（含 1 夹具） | 75 | `SearchAggregateTest` 3、`SearchAggregationTest` 14、`SearchMovieParsingTest` 10、`SearchRelevanceTest` 17、`SearchRepositoryPagingAndCacheTest` 9、`SearchRepositoryTest` 22 | **全部废弃/重写**（CMS 解析、跨源聚合、分页缓存、相关性） |
| `data/detail` | 2 | 47 | `DetailRepositoryTest` 26、`PlayUrlParserTest` 21 | **全部废弃/重写**（`ac=videolist/detail` 回退 + `vod_play_url` 解析） |
| `data/user` | 13（含 1 夹具） | 110 | `FavoritePersistenceTest` 9、`PlayProgressTest` 23、`PlayRecordPersistenceTest` 17、`SearchHistoryPersistenceTest` 9、`SearchHistoryTest` 9、`SourcePreferencePersistenceTest` 8、`AutoNextEpisodePreferenceTest` 8、`ExactMatchPreferenceTest` 8、`PlayerSpeedPreferenceTest` 8、`SharedPrefsUserDataStoreTest` 7、`UserDataStoreContractTest` 3、`InMemoryUserDataStoreTest` 1 | **大部分保留**；`SourcePreferencePersistenceTest`（8）随 `enabledBySourceApi/sourceOrder` 去留；`ExactMatchPreferenceTest`（8）随旧搜索开关去留；收藏/记录测试的键语义要改 |
| `ui/cast` | 2 | 35 | `CastControllerTest` 15、`CastLogicTest` 20 | **保留（最干净）**，不依赖旧模型 |
| `ui/components` | 1 | 4 | `PosterFallbackStateTest` 4 | **保留** |
| `ui/config` | 1 | 8 | `SourceSettingsControllerTest` 8 | **随旧播放源管理废弃** |
| `ui/detail` | 4 | 30 | `DetailControllerTest` 13、`DetailMetadataTest` 4、`DetailScreenStateTest` 5、`EpisodeRangesTest` 8 | `DetailControllerTest`/`DetailScreenStateTest`（18）绑定 `MovieDetail/PlaySource`，**重写**；`DetailMetadataTest`/`EpisodeRangesTest`（12）是通用分页/元信息展示，**可留** |
| `ui/favorites` | 2 | 17 | `FavoriteMappingTest` 5、`FavoritesControllerTest` 12 | 控制器逻辑保留、夹具随 `Favorite` 键改；`FavoriteMappingTest` 依赖 `AggregatedSource/PlaySource/MovieDetail`（5）**重写** |
| `ui/history` | 4 | 32 | `PlayHistoryControllerTest` 15、`ContinueWatchingControllerTest` 8、`PlayHistoryFormattingTest` 5、`ContinueWatchingTest` 4 | **保留但需改夹具**（`PlayRecord` 字段/键） |
| `ui/navigation` | 1 | 4 | `NavigationSkeletonTest` 4 | 路由骨架含 `detail/{sourceApi}/{vodId}`，**随路由改** |
| `ui/player` | 10 | **159** | `PlayerControllerTest` 42、`PlayerControllerPlaybackRecordTest` 24、`PlayerLogicTest` 16、`PlayerPlaybackEndedLogicTest` 14、`PlayerControlLogicTest` 14、`PlaybackResumeControllerTest` 14、`PlayerGestureLogicTest` 13、`PlayerCastCoexistenceLogicTest` 9、`NextLineSelectorTest` 7、`PlaybackUrlsTest` 6 | **行为断言保留、夹具与入口必须迁移**：除 `PlayerGestureLogicTest`(13) 外均构造 `PlayLine/Episode`（如 `PlayerControlLogicTest.kt:183-189`）；`PlaybackResumeControllerTest`(14) 构造 `PlaySource/MovieDetail`；`PlaybackUrlsTest`(6) 属旧 URL 形态 |
| `ui/search` | 7 | 44 | `SearchConfigStatusTest` 5、`SearchControllerAggregationTest` 2、`SearchControllerClearTest` 3、`SearchControllerExactMatchTest` 7、`SearchControllerSearchHistoryTest` 13、`SearchControllerTest` 10、`SearchUiStateSourceStatusTest` 4 | **全部废弃/重写**（搜索状态机与聚合/精确匹配/源状态） |
| `ui/settings` | 1 | 8 | `SettingsControllerTest` 8 | **保留** |
| `ui/theme` | 1 | 7 | `ThemeTest` 7（断言 `FreeTVLightColorScheme/FreeTVDarkColorScheme` 主色 #22C55E 与亮度契约） | **保留但改符号名**；若换品牌色需改断言 |
| 根 | 1 | 1 | `ExampleUnitTest` 1 | 脚手架，可删 |
| **合计** | **65** | **632** | | 纯旧模型/绑定旧类型而废弃或重写：`data/config` 18 + `data/source` 约 25 + `data/search` 75 + `data/detail` 47 + `ui/config` 8 + `ui/search` 44 + `ui/detail` 18 + `ui/favorites/FavoriteMappingTest` 5 + `ui/navigation` 4 ≈ **244 个 `@Test`（约 39%）直接作废**；另有 `ui/player` 159、`data/user` 部分、`ui/history` 32、`ui/favorites` 12 需改夹具但断言逻辑可留 |

### 5.2 Gradle 构建配置要点

- 模块：单 `:app`（`settings.gradle.kts:30`）；根 `build.gradle.kts` 仅声明 3 个插件 `apply false`；`gradle.properties` 开 `parallel`/`configuration-cache`/`caching`。
- 工具链：Gradle wrapper **9.9.4**（`gradle/wrapper/gradle-wrapper.properties:3`）；`gradle/gradle-daemon-jvm.properties` `toolchainVersion=25`（CI 用 JDK 21，`android-release.yml:23-27`）；AGP **9.5.0**、Kotlin **2.2.10**（`gradle/libs.versions.toml`）。
- `app/build.gradle.kts`：`namespace=com.github.shirorikka.freetv`(L8)、`applicationId` 同(L14)；`compileSdk 37`、`minSdk 35`、`targetSdk 37`、`versionCode 1`、`versionName "1.0"`；Java 11；Compose 开启；release `optimization.enable=true` 且 `packageScope` 仅 `androidx.**/kotlin.**/kotlinx.**`；`testOptions.unitTests.isReturnDefaultValues = true`（注释说明为了让 media3 `MediaItem.fromUri` 在 JVM 单测可构造，L38-42）。
- 依赖（`app/build.gradle.kts:45-73` / `libs.versions.toml`）：

| 类别 | 依赖（版本） | 与旧模型关系 |
|---|---|---|
| UI | Compose BOM 2026.02.01、material3、material-icons-core、ui/ui-graphics/ui-tooling(-preview)、activity-compose 1.8.0、navigation-compose 2.10.2、core-ktx 1.10.1、lifecycle-runtime-ktx 2.6.1 | 保留 |
| 播放 | media3-exoplayer / media3-exoplayer-hls / media3-ui **1.11.1** | 保留（HLS 必需） |
| 投屏 | `com.github.yinnho:UPnPCast:v1.3.0`（JitPack，唯一非 google/mavenCentral，`settings.gradle.kts:22-25`） | 保留（ADR-0003） |
| 网络/序列化 | OkHttp **4.12.0**、kotlinx-serialization-json **1.9.0** | 保留（通用） |
| 图片 | Coil **2.7.0** | 保留 |
| 持久化 | `androidx.room:room-runtime`、`room-ktx` **2.8.5** | **死依赖：全仓无 Room 注解/DB 代码**，可直接删；`data/user` 实为 SharedPreferences+JSON |
| 测试 | junit 4.13.2、kotlinx-coroutines-test 1.11.0、compose ui-test-junit4、ui-test-manifest、espresso 3.5.1、androidx test junit 1.1.5 | 保留；Compose UI 测试依赖目前无人使用（无 `createComposeRule` 测试） |

### 5.3 CI（`.github/workflows/android-release.yml`）

- 触发：`push` 到 `main` + `workflow_dispatch`；`permissions: contents: write`；并发组 `android-debug-release` 取消进行中。
- 单 job `build-and-release`（ubuntu-latest）：checkout v4 → JDK 21 temurin → setup-android v3（仅装 `platform-tools`，注释说明 Google 移除 `tools` 包会导致 sdkmanager 失败）→ `sdkmanager --install "platforms;android-37.0" "build-tools;36.0.0" "platform-tools"` → setup-gradle v4 → 缓存/生成 `~/.android/debug.keystore`（cache key `freetv-android-debug-keystore-v1`，保证真机覆盖安装签名一致）→ `./gradlew test --console=plain` → `./gradlew assembleDebug` → 复制为 `release-assets/FreeTV-debug.apk` → upload-artifact（`FreeTV-debug-apk-<run>`，保留 14 天）→ 删除旧滚动 Release `latest-build` → `softprops/action-gh-release@v2` 发布 prerelease `latest-build`（标题「FreeTV 开发版（最新构建）」）。
- 注意：CI 只跑 JVM 单测；**不**跑 lint、不跑 androidTest、只出 debug APK（无 release 签名构建）。改名时 CI 共 10 行命中（cache key ×2、资产名/标题/正文）。

---

## 6. 供决策票引用的要点清单（可留 vs 该删）

**建议保留（迁移成本低、价值独立于旧模型）**
- `data/cast` 5 文件 + `ui/cast` 2 文件（零旧模型依赖，只差供流入口适配）
- `ui/player` 播放器内核状态机/手势/投屏共存（需换 `PlayLine/Episode` 入参）
- `data/user` 的 `UserDataStore/SharedPrefsUserDataStore`、`ThemeMode`、播放进度算法、收藏/记录存储机制（键要换）
- `ui/history`、`ui/favorites/FavoritesController`、`ui/settings`、`ui/theme`、`ui/components`、`ui/navigation` 骨架、`PlayerScreen`/`MineScreen`
- `SourceApi`/`OkHttpSourceApi`/`HttpStatusException`/`ImageRequestHeaders` 可降级为通用网络层（若新模型仍走 HTTP）
- 文档流程件 `docs/agents/*`（除仓库名）、`AGENTS.md` 骨架

**建议随旧模型删除或重写**
- `data/config` 8、`data/source` 中 `CmsUrls/CoverUrl/ScriptedSourceApi`、`data/search` 4、`data/detail` 2
- `ui/config` 2、`ui/detail/DetailController`、`ui/search` 2、`ui/favorites/FavoriteMapping`、`ui/screens` 中 `SearchScreen/DetailScreen/ConfigSourceSection` 的旧模型部分
- 约 244 个直接作废的 `@Test`（`data/config`、`data/source` 旧协议、`data/search`、`data/detail`、`ui/config`、`ui/search`、`DetailController/DetailScreenState`、`FavoriteMapping`、`NavigationSkeleton`）
- 文档重置：`GLOSSARY.md` 的 CMS 术语（播放源/播放源配置/推荐配置 URL/影片详情/空结果源/疑似搜索不可用源/重试并切换线路）；ADR-0001 与 ADR-0004 标 Superseded 并重写；`AGENTS.md` 的「scaffold stage」与旧布局约定；新增 README
- 构建清理：`room-runtime`/`room-ktx` 死依赖；`ExampleUnitTest`/`ExampleInstrumentedTest` 脚手架

**数字备忘**：改名 152 文件 / 604 行（140 package + 389 import + 75 其他）；主代码 74 文件 / 12,835 行；单测 65 文件 / 632 `@Test` / 14,579 行；`strings.xml` 177 条；ADR 4 篇；CI 1 个 workflow；无 README、无 `docs/research/`、无 Room 实现。
