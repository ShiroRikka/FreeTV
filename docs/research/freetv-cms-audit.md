# FreeTV CMS 源处理链路现状盘点（issue #55）

> 盘点对象：`C:/Users/shiro/Documents/github/FreeTV`，`main` @ `9d69906`（工作区干净；本次只读调研，未改仓库）。
> 文中主代码路径若无前缀均为 `app/src/main/java/com/github/shirorikka/freetv/`，测试路径若无前缀均为 `app/src/test/java/com/github/shirorikka/freetv/`。
> 实测参考：`origin/research/cms-protocol:docs/research/cms-protocol.md`（issue #9，2026-12-18 实测 28 源）、`docs/adr/0004-search-paging-cache-year-merge-cover-fallback.md`、`origin/research/freetv-inventory:docs/research/freetv-inventory.md`（issue #43）。

## 0. 结论先行

1. **链路是「推荐配置 URL → 解析 `api_site` → 每源 `ac=videolist&wd=&pg=` 并发搜索 → 详情 `ac=videolist&ids=`（失败回退 `ac=detail&ids=`）→ `PlayLines` 解析线路/集 → 播放器 `PlaybackUrls` 兜底 `/play/<id>/index.m3u8`」**，全部为手写 Kotlin + OkHttp + kotlinx.serialization，无 DI、无 Room、无数据库（`MainActivity.kt:49-109`）。
2. **搜索/详情/解析三层对 ADR-0004 与 issue #9 实测结论的修复已基本落地**：`?url=` 包装源内层合并（`CmsUrls.kt:28-40`）、浏览器 UA + `Accept: application/json`（`OkHttpSourceApi.kt:61-67`）、主/旧契约回退（`SearchRepository.kt:196-219`）、多页合并 + 成功页缓存（`SearchRepository.kt:134-289`）、裸 URL 分集兜底（`PlayLines.kt:59-71,136-162`）、详情 `vod_id` 校验与 `ac=detail` 回退（`DetailRepository.kt:73-96,125-130`）、豆瓣图床 Referer（`ImageRequestHeaders.kt:29-43`）、`/play/<id>` 补 `/index.m3u8`（`PlaybackUrls.kt:13-34`）。
3. **「出不了结果/集数」的主因仍是源清单与网络，不是协议**：ADR-0004 实测 28 源中 8 个真正返回匹配结果，16 个网络层不可达（超时/重置/TLS EOF/代理 502/DNS），2 个 200 非 JSON（卧龙反爬 HTML、飘零 `closed`），1 个 403（无尽 Cloudflare），1 个合法 JSON 但忽略 `wd`（最大资源 `zuida`）。客户端只能做到「失败可见 + 单源重试 + 空/疑似不可用分类」，修不了死源。
4. **推荐配置本身是单点**：`RecommendedConfig.DEFAULT_URL` 硬编码为 `https://gh-proxy.org/github.com/hafrey1/LunaTV-config/raw/refs/heads/main/jin18.json`（`RecommendedConfig.kt:8-9`），依赖第三方 GitHub 代理 + 第三方仓库；无内置兜底源（ADR-0001），代理或仓库失效时只能吃旧缓存。
5. **配置缓存不按 URL 区分**（代码确认）：`SourceConfigRepository.loadOrFetch` 只判断缓存是否过期，不比较 `CachedConfig.url` 与当前 URL；换 URL 后刷新失败会静默展示旧 URL 的源且无错误提示（`SourceConfigRepository.kt:44-70`，`ConfigController.kt:54-79`）。
6. **配置拉取没有协程超时**：`sourceApi.fetch(url)` 裸调用（`SourceConfigRepository.kt:54`），只受 OkHttp 默认 connect/read/write 各 10s 约束；搜索/详情各有 8s `withTimeout`（`SearchRepository.kt:140,233,388`；`DetailRepository.kt:80,164`）。
7. **搜索第 1 页的 8s 预算被主契约与旧契约回退共用**（代码确认）：`withTimeout(timeoutMillis) { loadFirstPage(...) }` 包住两次 fetch（`SearchRepository.kt:139-140,200-210`），主契约慢时旧契约几乎没时间；慢源（实测豪华资源约 4.8s）叠加代理后可能直接 `Timeout`。
8. **并发无上限、无退避重试**：每源一个协程，28 源同时打，后续页再并发 2 个；`OkHttpSourceApi` 单次 enqueue，失败不自动重试（仅用户手动单源重试），超时/HTTP/解析/网络四类原因在 UI 可见可重试（`SearchRepository.kt:82-88,163-188`；`SearchController.kt:292-308`）。
9. **`/play/<id>` 能救、`/share/<id>` 救不了**：`PlaybackUrls.resolve` 只对 `/play/<单段>` 追加 `/index.m3u8`；`ffzyapi`/`ukuapi` 第一线路是 `/share/<id>` HTML，原样交给 ExoPlayer/电视会失败，且详情默认选中第 0 条线路（`PlaybackUrls.kt:13-34`；`DetailController.kt:268`；`DetailScreen.kt:196-260`），用户需手动切线路。
10. **续播校验只看下标不看名字**（代码确认）：`PlaybackResumeController.resume` 只校验 `lines[lineIndex]` 存在且 `episodeAt(episodeIndex)` 存在，不比对记录里的 `lineName`/`episodeName`；源侧线路或集顺序变化时会静默播到别的集（`PlaybackResumeController.kt:79-82`）。`PlayProgress.resumePositionMs` 才按「下标 + 集名」判断是否同一集（`PlayProgress.kt:65-71,80-100`）。
11. **字符编码/BOM 无兜底**（代码确认未处理；实测样本全 UTF-8）：`OkHttpSourceApi` 直接 `body.string()`（按 `Content-Type` charset，缺省 UTF-8，`OkHttpSourceApi.kt:39`），`parsePage`/`parseDetail` 对原文直接 `parseToJsonElement`，不 `trim()`、不去 BOM（`SearchRepository.kt:312`；`DetailRepository.kt:118`）。换成 GBK 源或带 BOM 响应会 `ParseError`/乱码——对 28 源样本未观察到，属潜在缺口。
12. **「精确匹配」实为「包含过滤」**：默认开启，只保留规整标题 `contains` 规整查询的卡片（`SearchRelevance.kt:94-96`；`UserData.kt:116`）；且用卡片 `title`（配置顺序首个非空片名）判定，可能误伤另一源标题含关键词的卡片。
13. **搜索缓存是进程内 `ConcurrentHashMap`**：键 `(api, keyword, page)`，TTL 10 分钟、上限 500 条、仅成功页（含成功空结果）写入、失败不缓存、不持久化（`SearchRepository.kt:197,230,270-289,369-373,378,391-397`）。搜索与单源重试共享；10 分钟内重复搜索不重新打网络。
14. **收藏/播放记录/源偏好全部以 `sourceApi` 字符串为键**：`(sourceApi, vodId)`（`Favorite.kt:18-21`；`PlayRecord.kt:48-53`；`UserData.kt:52,55`）。换配置 URL 导致 api 字符串变化后，收藏与播放记录变孤儿（`SourceMissing`/`canOpenDetail=false`），源启用/排序偏好静默失效（`PlaybackResumeController.kt:68`；`ContinueWatchingController.kt:61-71`）。
15. **测试很厚但全是 JVM 假数据**：相关测试 30+ 个文件、约 300+ `@Test`，用 `ScriptedSourceApi` 与内联 JSON 字符串夹具，无真实网络/真机集成测试、无固定 JSON 夹具文件（`app/src/test` 下无 `resources` 目录）。

---

## 1. 配置与源模型（`data/config`）

### 1.1 类型与字段

| 类型 | 字段 / 方法 | 实际行为 | 证据 |
|---|---|---|---|
| `PlaySource` | `name`, `api`, `detail: String?` | `name` 展示名；`api` 搜索/详情基址；`detail` **解析后从未被任何生产代码读取**（全仓 `source.detail`/`PlaySource.detail` 零命中） | `SourceConfig.kt:10-14`；`SourceConfigParser.kt:47` |
| `SourceConfig` | `sources`, `cacheTimeSeconds` | `cacheTimeSeconds` 仅来自配置根 `cache_time`，缺失/非法为 0 | `SourceConfig.kt:23-26` |
| `SourceConfigException` | — | 根节点非 JSON 对象、JSON 整体不可解析时抛 | `SourceConfig.kt:29` |
| `SourceConfigParser` | `parse(rawJson)` | 根必须 `JsonObject`；`cache_time` 取 `JsonPrimitive.content.toLongOrNull() ?: 0`（数字或数字字符串均可，浮点/布尔→0）；`api_site` 非对象→空列表；逐条 `api` trim 后非空才保留；`name` 空白回退为 key（**不 trim**）；`detail` 非空白保留（不 trim） | `SourceConfigParser.kt:21-51` |
| `ConfigStore` / `CachedConfig` | `url`, `rawJson`, `fetchedAtEpochMs`；`loadCachedConfig/saveCachedConfig/loadCustomUrl/saveCustomUrl` | 上次成功配置原文 + 拉取时间 + 自定义 URL | `ConfigStore.kt:4-19` |
| `SharedPrefsConfigStore` | prefs `freetv_config`：`config_cached_url` / `config_cached_raw_json` / `config_cached_fetched_at` / `config_custom_url` | `apply()` 异步落盘；`loadCustomUrl` 空白视为未设置 | `SharedPrefsConfigStore.kt:13-40`；`MainActivity.kt:49-55` |
| `InMemoryConfigStore` | 纯内存 | 测试/预览 | `InMemoryConfigStore.kt:6-21` |
| `RecommendedConfig` | `DEFAULT_URL` | `https://gh-proxy.org/github.com/hafrey1/LunaTV-config/raw/refs/heads/main/jin18.json`（28 源） | `RecommendedConfig.kt:8-9` |
| `SourcePreferences` | `isEnabled` / `orderedSources` / `orderedEnabledSources` / `withSourceEnabled` / `withSourceMoved` | 以 `api` 为键：缺失=启用；排序按 `UserData.sourceOrder` 中出现的 api 在前、未列出的按配置顺序稳定追加；写操作只接受当前配置中的 api；移动时物化完整顺序 | `SourcePreferences.kt:18-75` |

### 1.2 `SourceConfigRepository` 生命周期（代码确认）

- `currentUrl()` = `loadCustomUrl() ?: RecommendedConfig.DEFAULT_URL`（`SourceConfigRepository.kt:32`）。
- `load()`（冷启动）/`refresh()`（手动强制）→ `loadOrFetch(force)`（`:39-42`）。
- 命中缓存条件：`!force && cached != null && cachedConfig != null && !isExpired(cached, cachedConfig)`；过期判定用**缓存自身解析出的** `cacheTimeSeconds`：`now >= fetchedAt + cacheTime*1000`（`:49-51,75-76`）。`cache_time=0/缺失/负数` → 每次冷启动必重拉；`cache_time` 极大 → 长期不刷新。
- 拉取失败（非协程取消）→ 有旧缓存则**静默回退**（无论是否过期，`fromCache=true`，无 error）；从未成功过才 `Failure`（`:60-69`）。
- 协程取消不算失败，向上抛（`:60-61`）。
- **缺口 A（缓存不按 URL 区分）**：`loadOrFetch` 不比较 `cached.url` 与当前 `url`；`ConfigController.updateUrl` 保存新 URL 后 `refresh()` 失败 → 回退旧 URL 的 `rawJson`，`error=null`、`fromCache=true`，UI 只显示「来自缓存」而不知是旧 URL 的源（`ConfigController.kt:54-79`；`SourceConfigRepository.kt:44-70`）。单测 `customUrlOverridesRecommendedUrlOnNextLoad` 只覆盖成功路径（`data/config/SourceConfigRepositoryTest.kt:143-157`）。
- **缺口 B（无超时）**：`sourceApi.fetch(url)` 未包 `withTimeout`（`:54`），只受 OkHttp 默认超时约束。
- **缺口 C（无 `code`/`api_site` 语义校验）**：只认 `api_site` 对象形状；MoonTVPlus/其他配置的 `sites` 等格式不支持；重复 `api` 不去重（`SourceConfigParser.kt:35-48`）。

### 1.3 配置到搜索/设置页的接线

- `MainActivity`：`ConfigController(SourceConfigRepository(OkHttpSourceApi(), SharedPrefsConfigStore(prefs)))`；`SearchController(repository = SearchRepository(sourceApi), sourcesProvider = sourceSettingsController::enabledSources, userDataStore)`（`MainActivity.kt:50-72`）。
- `SourceSettingsController.enabledSources()` = `SourcePreferences.orderedEnabledSources(当前配置源, 会话偏好)`，偏好冷启动从 `UserDataStore` 读取并「本地优先」合并（`SourceSettingsController.kt:100-101,163-166`）。
- `ConfigController.start()` 由 `FreeTvNavHost` 的 `LaunchedEffect(configController)` 触发（`ui/navigation/FreeTvNavHost.kt:116-118`）。
- 搜索首屏配置状态 `resolveSearchConfigStatus`：有启用源→Ready；否则 error 优先→Error；有 config→NoSources；否则 Loading（`ui/search/SearchConfigStatus.kt:26-33`；`FreeTvNavHost.kt:86-89`）。非 Ready 时搜索按钮禁用、IME Search 不触发（`ui/screens/SearchScreen.kt:158,197,216`）。

---

## 2. 请求层（`data/source`）

### 2.1 URL 构造（`CmsUrls`）

| 方法 | 结果 | 证据 |
|---|---|---|
| `build(api, params)` | `api` 查询串以 `url=` 开头且不含 `&`（打包代理源）→ 解码内层 URL、把 `params` 并入内层（内层有 `?` 用 `&` 否则 `?`）、整体 `URLEncoder.encode` 回 `url=` 值；否则普通拼接：`api` 以 `?`/`&` 结尾直接续接，含 `?` 用 `&`，否则 `?` | `CmsUrls.kt:28-40,57-62` |
| `search(api, keyword, page=1)` | `ac=videolist&wd=<enc>&pg=<page>` | `CmsUrls.kt:43-44` |
| `legacySearch(api, keyword)` | `wd=<enc>`（无 `ac`、无 `pg`） | `CmsUrls.kt:47-48` |
| `encodeQueryValue` | `URLEncoder.encode(UTF-8)` 后把 `+` 换回 `%20` | `CmsUrls.kt:54-55` |
| 详情 URL（`DetailRepository.detailUrl`） | `CmsUrls.build(api, "ac=videolist|detail&ids=<enc>")` | `DetailRepository.kt:99-100` |

- 与实测一致：`&` 直拼包装源会 404，现已按 issue #9 推荐的内层合并编码实现（`cms-protocol.md` §2.3）；单测覆盖普通/已有查询/尾斜杠/包装源（`data/source/CmsUrlsTest.kt` 9 个 `@Test`）。

### 2.2 `SourceApi` / `OkHttpSourceApi`

| 项 | 实际行为 | 证据 |
|---|---|---|
| 接口 | `suspend fun fetch(url: String): String`，只返回原始文本，不解析 | `SourceApi.kt:9-15` |
| 客户端 | `OkHttpClient()` 默认构造：**未设任何超时/拦截器/代理**；OkHttp 4.12 默认 connect/read/write 各 10s、`callTimeout=0`、`retryOnConnectionFailure=true`、`followRedirects=true`（含 http↔https 跟随） | `OkHttpSourceApi.kt:22`；`gradle/libs.versions.toml:11` |
| 请求头 | `User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) ... Chrome/122.0.0.0 Safari/537.36`；`Accept: application/json`；**无 Referer** | `OkHttpSourceApi.kt:58-67`；`CmsUrls.kt:20-22` |
| 取消 | `suspendCancellableCoroutine` + `invokeOnCancellation { call.cancel() }`，使 `withTimeout(8s)` 能真正中断慢源 | `OkHttpSourceApi.kt:25-28` |
| 成功判定 | `response.isSuccessful`（2xx）；否则 `HttpStatusException(code, url)`（继承 `IOException`） | `OkHttpSourceApi.kt:36-37`；`HttpStatusException.kt:12-15` |
| 响应体 | `result.body?.string()`，空 body 抛 `IOException`；**字符集取自 `Content-Type`，缺省 UTF-8；不 trim、不去 BOM** | `OkHttpSourceApi.kt:39-40` |
| 重试 | 无应用层重试；OkHttp 仅对连接层故障可能重试；HTTP 403/5xx、读超时、解析失败不自动重试 | `OkHttpSourceApi.kt:28-54` |
| 错误分类（搜索层） | `TimeoutCancellationException`→`Timeout`；`HttpStatusException`→`HttpError`；`SourceParseException`→`ParseError`；其他 `IOException`/`Exception`→`NetworkError`；协程取消向上抛 | `SearchRepository.kt:139-158`；`SearchModels.kt:30-48` |
| 测试 seam | `ScriptedSourceApi`：按 URL 查表返回/失败/延迟，记录 `fetchedUrls` 与 `maxInFlight` | `ScriptedSourceApi.kt:8-38` |

- 说明：`retryOnConnectionFailure=true` 是 OkHttp 默认值（知识，非仓内代码），对「连接被重置/多 IP 切换」可能透明重试一次；对 TLS EOF/读超时/HTTP 403 不生效。
- 重定向：OkHttp 默认跟随；跟随后的最终响应按普通 2xx 处理（若被重定向到 HTML 页 → `ParseError`）。仓内无自定义重定向逻辑。

### 2.3 封面地址与图片请求头

- `CoverUrl.normalize(raw, api)`：空白/含内部空白或控制字符→null；`//host/…`→补 `https:`；`http(s)://…`→仅 trim 原样保留（含 `//` 双斜杠路径）；其他 scheme→null；相对路径→按 `api` 的 `scheme://authority` 补全；最后 URI 校验（需 http/https 且 authority 非空）。搜索与详情共用（`CoverUrl.kt:24-68`；`SearchRepository.kt:343`；`DetailRepository.kt:134`）。
- `ImageRequestHeaders.apply`：统一覆盖 `User-Agent`（浏览器 UA）与 `Accept: image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8`；仅 `*.doubanio.com`（含根域、忽略大小写与末尾点）加 `Referer: https://movie.douban.com/`；`ImageHeadersInterceptor` 挂到 Coil 的 OkHttpClient（`ImageRequestHeaders.kt:13-50`；`FreeTvApplication.kt:15-22`）。Coil 2.7.0（`gradle/libs.versions.toml:16`），其 OkHttp 客户端同样未设自定义超时（默认 10s）。
- 封面加载回退：`PosterFallbackState`（主封面 + 候选去重 → 依次切换 → 全部失败延迟 2s 重试主封面一次 → 占位图）+ `PosterImage`（`ui/components/PosterFallback.kt:12-66`；`ui/components/PosterImage.kt:33-79`）。仅聚合卡片传 `fallbackPosterUrls = card.posterCandidates`（`ui/screens/SearchScreen.kt:1032-1036`）；搜索首屏「继续观看」、详情页、收藏页只传单 URL（`SearchScreen.kt:414`；`DetailScreen.kt:379`）。

---

## 3. 搜索链路（`data/search` + `ui/search`）

### 3.1 并发模型与快照

- `SearchRepository.search(sources, keyword)` 返回 `Flow<SearchAggregate>`：空源/空关键词立即发一个 `completed=total` 的空快照（`SearchRepository.kt:64-76`）；否则先发 `0/N`，再在 `coroutineScope` 内**每源一个 `launch`** 执行 `querySourceProgressive`，经 `Channel.UNLIMITED` 汇总，边收边发（`:78-111`）。
- 每源内部：第 1 页 `withTimeout(8s)`（主契约 + 可能的旧契约回退共用）；`pagecount>1` 时对第 2..`min(pagecount, 3)` 页**并发**各发一个 `withTimeout(8s)`，按页码顺序合并后原位替换该源条目（`:134-189`）。
- `completed = groups.size`（只随第 1 页返回增长，后续页合并原位替换不增），`finished = completed >= total`；但 `SearchController.searching` 直到整个 Flow 结束才置 false（`SearchModels.kt:79-98`；`SearchController.kt:246-259`）。即：第 1 页全部返回后仍可能显示进度条直到后续页结束。
- 无并发上限/信号量：28 源 × 最多 3 页 ≈ 最多 84 请求（第 1 页 28 并发，之后各源 2 页并发）。
- `SearchController`：新搜索 `searchGeneration++`、取消旧 `searchJob` 与所有重试；迟到快照按代次丢弃（`SearchController.kt:220-260`）。`clearSearch()` 清空聚合/关键词/过滤/重试并取消在途任务（`:267-282`）。单源重试 `retrySource` 仅允许「非搜索中 + 该源在失败列表 + 未在重试中」，调 `repository.querySource`，成功后 `aggregate.withSourceResult` 原位替换（`:292-338`）。

### 3.2 第 1 页解析、回退与多页合并

- `loadFirstPage`：先查缓存；主契约 `CmsUrls.search(api, keyword)`（带 `pg=1`）→ `parseOrNull`；**主契约可解析且 `listed > 0`**（`list` 原始长度，不是过滤后条数）→ 采用，`paginated=true`、`pageCount` 取 `pagecount`；否则再发旧契约 `?wd=`，`parsePage` 失败抛 `SourceParseException`、成功则 `pageCount=1, paginated=false`；最后写缓存（`SearchRepository.kt:196-219,310-327`）。
- 细节：主契约 `list` 存在但条目全被过滤（如全是 0 集）→ `listed>0` → 成功空结果，不回退、不标失败（`:202-207,325-326,340`）；主契约 JSON 不可解析 → `parseOrNull=null` → 尝试旧契约；旧契约也非 JSON → `ParseError`（非 JSON 源实际打 2 次请求，但共用同一个 8s 预算）；网络/HTTP/超时直接失败，不回退（`:139-158`）。
- `pagecount`：`stringOrNull("pagecount")` 兼容 int/str，trim 后 `toIntOrNull`，`>0` 才用，否则 1（`:320-324`）。
- 后续页 `loadExtraPageOrNull`：查缓存 → `withTimeout(8s) fetch(search(api, keyword, page))` → `parsePage` → 成功（含空）写缓存；超时/异常返回 `emptyList()` 被调用方忽略，不标整源失败、不缓存失败（`:225-249`）。调用方只在 `movies.isNotEmpty()` 时并入（`:176-186`）。
- `mergePages`：第 1 页在前，后续页按页码升序追加；非空 `vodId.trim()` 去重保留首次出现；空 `vodId` 不去重（`:252-268`）。
- `querySource`（单源重试）：空关键词直接返回成功空结果；否则取 `querySourceProgressive(...).last()`（`:122-128`）。

### 3.3 缓存

| 项 | 实际值 | 证据 |
|---|---|---|
| 键 | `CacheKey(api, keyword, page)`，`keyword` 为 trim 后原文（大小写敏感） | `SearchRepository.kt:197,230,369-373` |
| TTL | `DEFAULT_CACHE_TTL_MILLIS = 10 * 60 * 1000`（10 分钟） | `:55,391` |
| 写入 | 仅成功页（含成功空结果、后续页空结果）；第 1 页缓存 `movies/pageCount/paginated`，后续页 `pageCount=1,paginated=false` | `:217,236-239` |
| 不写入 | 超时/HTTP/解析/网络失败 | `:139-158,232-248` |
| 容量 | `MAX_CACHE_ENTRIES = 500`；写入前清过期，仍 `>=500` 时淘汰 `expiresAt` 最早者 | `:280-289,397` |
| 生命周期 | 进程内 `ConcurrentHashMap`，不持久化；`SearchRepository` 在 `MainActivity` 单例，跨搜索与单源重试共享 | `:378`；`MainActivity.kt:69` |
| 关闭 | `cacheTtlMillis <= 0` 时禁用缓存 | `:270-271,280-281` |

### 3.4 条目解析（`parseMovie`）

- 只取对象；`vod_name` trim 后非空否则跳过；`vod_play_from`/`vod_play_url` 交 `parsePlayLines`，`episodeCount = 各线路集数最大值`，**为 0 的条目直接丢弃**；`vod_id` trim 后字符串（缺失为空串）；`vod_pic` 经 `CoverUrl.normalize(…, api)`；`vod_year` trim 后必须匹配 `\d{4}` 整串；`vod_remarks` trim 非空（`SearchRepository.kt:329-353,384-385`）。
- 不读 `code`、`total`、`type_name`、`vod_content` 等（`SearchRepository.kt:310-353`）。
- `SearchMovie.hasDetail = vodId.isNotBlank()`（`SearchModels.kt:25-26`）。

### 3.5 跨源聚合（`SearchAggregation`）

| 规则 | 实际行为 | 证据 |
|---|---|---|
| 规整片名 | 全角 ASCII（U+FF01..FF5E）与全角空格→半角；trim + 连续空白压成单空格；ASCII `A-Z`→小写；中文原样 | `SearchAggregation.kt:133-141,288-292` |
| 规整年份 | 全角→半角 + trim；空白→null | `:144-149` |
| 聚合键 | `规整片名` 或 `规整片名\u0000规整年份` | `:155-159` |
| 输入顺序 | 先剔除失败源，再按 `sourceOrder`（本次搜索的启用源配置顺序）稳定排序；不在列表中的源排最后 | `:179-182` |
| 同源同（片名, 年份） | 只保留集数较多的一条（并列保留先出现） | `:262-269` |
| 无年份条目 | 同规整片名存在有年份子卡时**并入每一张**有年份卡（同源冲突取集数多者，并列保留有年份条目）；无任何有年份卡时才单独成无年份卡 | `:168-170,206-230` |
| 卡片字段 | `title`/`posterUrl`/`year`/`remarks` 取配置顺序中首个非空；`episodeCount` 取最大 | `:240-253` |
| 默认源 | 集数最多的源条目；并列取配置顺序靠前（`sources` 已按配置顺序排） | `:77-80` |
| 封面候选 | 各源非空 `posterUrl` 去重、保持配置顺序，首项即 `posterUrl` | `:89-90` |
| 源过滤 | `sourceFilter != null` 只保留含该源条目的卡片（卡片内容仍为完整合并）；`openEntry` 优先取过滤源条目 | `:96-101,236` |
| 打开目标 | 主源=`openEntry`；`candidates`=其余 `hasDetail` 的源条目（按配置顺序） | `:107-115` |
| 输出顺序 | 按首次出现顺序（有年份卡按该年份首次出现，无年份卡按无年份条目首次出现） | `:171,204-235` |

- 缺口/注意：聚合键不含 `type_name`/分类，同名同年不同片（如电影/剧集/动漫同名）会被并成一张卡；`defaultEntry` 不要求 `hasDetail`——若集数最多的源 `vod_id` 为空，卡片打开条目 `hasDetail=false`，UI 直接禁用整张卡片（含收藏按钮），即使同卡其他源有 id（`SearchAggregation.kt:77-80,96-115`；`SearchScreen.kt:816-824`）。

### 3.6 搜索状态里的三类非成功源（ADR-0004）

| 类别 | 判定 | 展示 | 证据 |
|---|---|---|---|
| 失败源 `failedSources` | `failureReason != null`（Timeout/HttpError/ParseError/NetworkError） | 「失败 N」芯片展开：源名 + 原因文案 + 单源重试；不可选为过滤源 | `SearchController.kt:56-58`；`SearchScreen.kt:725,777-787,839-929` |
| 空结果源 `emptyResultSources` | 非失败且 `movies.isEmpty()`（含 `list=[]`、缺 `list`、全 0 集被过滤、旧契约空） | 结果区小字列出源名，不计失败 | `SearchController.kt:60-64`；`SearchScreen.kt:945-954` |
| 疑似搜索不可用 `suspectedSearchUnavailableSources` | 非失败、`movies` 非空、且整组**没有任何**影片的规整片名 `contains` 规整关键词；关键词规整后为空时返回空 | 结果区红字提示，不计失败、不删结果 | `SearchController.kt:70-82`；`SearchScreen.kt:955-964` |

- 实测对应：卧龙（反爬 HTML）→ `ParseError`；飘零（`closed`）→ `ParseError`；无尽（403）→ `HttpError`；16 个网络失败 → `Timeout`/`NetworkError`；最大资源（忽略 `wd`）→ 成功但被标「疑似搜索不可用」（其条目仍会参与聚合，但默认开启的「精确匹配」包含过滤会把它们滤掉，`SearchRelevance.kt:94-96`）。
- 疑似不可用判定是「整页 0 条标题包含关键词」：若某源只返回部分相关结果（如 19/20 命中），不会误标；若源对关键词做模糊同义返回且标题都不含原词，会被误标（代码行为，未实测到）。

### 3.7 精确匹配与相关性排序

- `SearchUiState.visibleMovies = SearchRelevance.sortAndFilter(aggregatedMovies, keyword, exactMatchEnabled, currentYear)`（`SearchController.kt:101-107`）。
- 过滤：`exactMatch && 规整查询非空` → 只保留 `normalizeTitle(card.title).contains(normalizeTitle(query))`（`SearchRelevance.kt:93-98`）。**注意这是包含过滤，不是精确相等**；`UserData.DEFAULT_EXACT_MATCH_ENABLED = true`（`UserData.kt:116`），偏好持久化（`SearchController.kt:179-195`）。
- 评分（总分 = 文本分 + 年份分）：
  - 完全相等 100；前缀 80；包含 60；否则 Levenshtein 相似度映射 `20 + round(20*相似度)` 夹在 20..40（`SearchRelevance.kt:26-30,47-66,132-153`）。
  - 年份分（基准 `currentYear`，默认 `Year.now()`）：距今 0..5 年 +10；6..10 年 +5；11..20 年 +2；更早/未来/非法/缺失 +0（`:69-78`）。
- 排序：总分降序 → 年份降序（缺失/非法最后）→ 规整标题升序 → 稳定保持输入顺序（`:99-126`）。
- 缺口：过滤用卡片 `title`（配置顺序首个非空片名）；若首个源片名带季/副标题而另一源片名恰好含关键词，该卡可能被过滤掉（代码可推出，未实测）；「精确匹配」命名与「包含」语义不符，易被理解为严格相等。

### 3.8 继续观看与搜索历史

- 继续观看：`continueWatching(records)` = `hasValidKey && !completed && positionMs > 0`，按 `updatedAtMillis` 倒序（`ui/history/ContinueWatchingController.kt:23-25`）；`items` 由 `PlayHistoryController.records` 派生（`StateFlow`），进入搜索首屏 `LaunchedEffect(Unit) { continueWatchingController.refresh() }` 重读存储（`SearchScreen.kt:170`）；仅在 `state.aggregate == null` 的首屏渲染（`SearchScreen.kt:227-235,328-334`）。
- 点击续播：`FreeTvNavHost.onResumeContinue` 取最新配置全部源 + 启用源 api 集合，调 `continueWatchingController.resume` → `PlaybackResumeController.resume`；成功后 `playerController.start(lines, lineIndex, episodeIndex, movie)` 并导航到播放页（`FreeTvNavHost.kt:109-114,175-186,320-330`）。失败按 `ResumeResult` 给 snackbar 文案，`canOpenDetail` 时提供「去详情」降级（`ContinueWatchingController.kt:39-90`；`SearchScreen.kt:246-275`）。
- 搜索历史：非空关键词即记录（去首尾空白、按 `normalizeTitle` 规整键去重置顶、上限 20 条、持久化串行写最新值）；空关键词不搜索（`SearchController.kt:220-245`；`data/user/SearchHistory.kt:19-44`）。

---

## 4. 详情与选集（`data/detail` + `ui/detail`）

### 4.1 `DetailRepository.fetchDetail`

- 空/空白 `movieId` → 立即抛 `DetailFetchException("缺少影片 ID")`，不发请求（`DetailRepository.kt:70-71`）。
- 尝试序列：`ac=videolist&ids=<enc>` → `ac=detail&ids=<enc>`，每次独立 `withTimeout(8s)`；任一次成功即返回；两次都失败抛最后一个（前者挂为 suppressed）。超时、网络异常、JSON 不可解析、空 list、`vod_id` 不匹配、缺 `vod_name` 都会触发回退（`:73-96`）。
- 校验（`parseDetail`）：根必须 `JsonObject`；`list` 必须 `JsonArray`；首元素必须对象；`vod_id`（int/str 的 `.content`）trim 后必须 `== expectedId`；`vod_name` trim 非空；**不校验 `code`**（实测部分源省略/变体）；`vod_pic`/`vod_content`/`vod_year`/`type_name`/`vod_remarks` 缺失→null；`vod_play_url` 缺失/脏→无线路但详情仍成功（`playable=false`）（`:117-147`）。
- 字段：`synopsis = stripHtml(vod_content)`（`<br>`→`\n`、去标签、解码 `&nbsp;/&amp;/&lt;/&gt;`、`[ \t]+`→单空格；不处理 `&quot;`/`&#39;`/`\r`）；`year`/`category`/`remarks` trim 非空；`posterUrl` 走 `CoverUrl.normalize(…, source.api)`（`:132-160`）。
- 超时：`DEFAULT_TIMEOUT_MILLIS = 8_000L`/次，最坏 16s（`:80,164`）。
- 无仓库级缓存：详情缓存只在 `DetailController.detailsBySource`（内存，键 `api\u0000vodId`，`open()` 新影片时清空，切回已加载源直接复用；切源失败保留其他源缓存）（`DetailController.kt:110,119-146,167-202,290`）。

### 4.2 `parsePlayLines`（`PlayLines.kt`）

| 输入形状 | 处理 | 证据 |
|---|---|---|
| 整串无 `$` 但含 `://` | 按 `#` 切，保留带 scheme 的裸 URL；1 条→单集（线路名=首个 `vod_play_from` 名或「正片」）；多条→自动 `第1集…`，线路名同上（只用第一个线路名） | `PlayLines.kt:59-71` |
| 线路名在 `vod_play_from`（`$$$` 分隔，trim、去空、去纯分隔符） | `vod_play_url` 按 `$$$` 切线路体（无 `$$$` 时按 `###`），按位置配对；某线路名无对应体→丢弃；多出的体忽略 | `:52-54,73-82,113-118` |
| 线路名内嵌（`线路名$…`，`$` 前非空、非纯分隔符、不含 `://`） | 按首个 `$` 拆线路名与集段；无内嵌名的段命名为 `线路N`（仅一段且无任何内嵌名时为「正片」） | `:86-106,126-133` |
| 单线路集段 `集名$url#集名$url` | 按 `#` 切；无 `$` 的段只在匹配 `^[A-Za-z][A-Za-z0-9+.-]*://\S+$` 时作为裸 URL 分集并自动命名 `第N集`，否则跳过；`$` 前含 `://` 视为地址自身含 `$`，整段按裸 URL 处理；`集名$url` 中名或地址为空则跳过 | `:136-162,165,177` |
| 可播判定 | **不按扩展名/域名/是否 `.m3u8` 判定**；`/play/<id>`、`/share/<id>` 原样保留为集地址 | `:39-40` |
| 空/脏 | `vod_play_url` 空→空线路；线路无有效集→整条丢弃；`Episode(name,url)` | `:49-50,158-160`；`PlayLines.kt:4-19` |

- 注意点（代码确认）：`集名$url` 分支**不校验 `url` 的 scheme**，`第1集$abc` 或相对路径也会成为分集，到播放器才失败；裸 URL 分支才校验 scheme。`vod_play_from` 非空但段数少于 `vod_play_url` 的线路体时，多出的体被忽略（`:76-82`）。
- 实测覆盖：`ukuapi88` 的裸 URL 分集（`###` 不行、`$$$` 分行）已由形状 1 + 裸 URL 兜底覆盖；`jinyingzy` 的 `/play/<id>` 不再被误杀（`cms-protocol.md` §7）。

### 4.3 `DetailController` 与 UI

- 状态：`loading/detail/error/selectedLineIndex/selectedEpisodeIndex/candidates/sources/selectedSource/selectedVodId`；`selectedLine` 取 `lines[selectedLineIndex]`；`canSwitchSource = sources.size > 1`（`DetailController.kt:48-81`）。
- `open(source, movieId, candidates)`：取消旧请求、`loadGeneration++`、清缓存；主源在首位，候选按 `api+vodId` 去重追加；`sources` 选项；成功 → `selectedLineIndex=0`、`selectedEpisodeIndex=firstEpisodeIndex`（第 0 线路有集则 0，否则 null）；失败 → `error=true` 可重试（`:119-146,252-285,293-294`）。
- `selectSource`：不在 `sources` 或已是当前源→忽略；已缓存→直接展示并重置到第 0 线第 0 集；否则 loading 后拉取（`:167-202`）。
- `selectLine(index)`：下标非法保持不变；按**同名集**在新线路定位，找不到退回第 0 集（`:225-241`）。`selectEpisode(index)`：仅记录高亮下标（`:244-249`）。
- 阶段判定 `detailScreenPhase`：源不在配置→Error；状态不匹配路由主目标→Loading；然后 Error > Content > Loading > Empty（`DetailPresentation.kt:52-65`）。
- 路由：`LaunchedEffect(sourceApi, vodId, source)` 仅当 `source != null` 且 `openedDetailKey != target` 时 `open`，否则 `failOpen()`（`FreeTvNavHost.kt:289-300`）；从收藏/继续观看进入不带候选（`FreeTvNavHost.kt:206-214,187-195`）。
- 选集网格每页 50 集（`DetailPresentation.kt:3-35`）。

### 4.4 与播放器 / 续播 / 投屏的耦合点

| 耦合点 | 行为 | 证据 |
|---|---|---|
| 详情 → 播放 | 点选第 `index` 集：`onPlayEpisode(detail.lines, selectedLineIndex, index)`；NavHost 用当前选中源的 `api+vodId` 与 `detail` 标题/封面/年份/备注组 `PlaybackMovieInfo`，`detailController.selectEpisode(index)`，`playerController.start(lines, lineIndex, episodeIndex, movie)`，导航 Player | `DetailScreen.kt:196-198,260`；`FreeTvNavHost.kt:264-285` |
| 播放地址兜底 | `loadCurrent`：`PlaybackUrls.resolve(episode.url)` → `MediaItem.setUri/setMediaId`；相同地址不重建（除非 reload）；投屏中 `playWhenReady=false` | `PlayerController.kt:756-780` |
| `/play/<id>` | 仅 http/https、路径匹配 `/play/<单段>`（可带尾斜杠/查询/片段）→ `<原 path 去尾斜杠>/index.m3u8` + 原查询/片段；`/share/<id>`、已有扩展名、`/play/a/b` 原样返回 | `PlaybackUrls.kt:13-34` |
| 播放失败 | `onPlaybackFailed` → 标记当前线路失败、可 `retryAndSwitchLine` 切下一条未失败线路；全部失败 `allLinesFailed`（`PlayerLogic.markCurrentLineFailed`/`retryAndSwitchLine`） | `PlayerController.kt:216-238`；`ui/player/PlayerLogic.kt:162,193` |
| 播放记录保存 | 键 `(sourceApi, vodId)`；周期 5s 节流 + 暂停/退出保存；`PlayProgress.progressRecord` 判完成（≥95% 或距结尾 ≤10s 或 ended）；切集/换线/重播 `resetRecord` 置 0 未完成；`capturePlayback` 在未 READY 且无进度时不覆盖旧记录 | `PlayerController.kt:207-214,573-584,615-697`；`PlayProgress.kt:44-62,116-152` |
| 续播定位 | `start` 后 `lookupResumePosition`：读 `playRecords` → `findRecord(sourceApi, vodId)` → `resumePositionMs(record, episodeIndex, episodeName)`（同下标且同名、未完成、位置>0、未达完成阈值）→ 记 `pendingSeekMs`，READY 后 `seekTo` 一次 | `PlayerController.kt:524-566`；`PlayProgress.kt:64-100` |
| 历史/继续观看续播 | `PlaybackResumeController.resume`：键有效 → 源在当前配置 → 源已启用（可传 null 跳过）→ `fetchDetail` 重拉最新详情 → **按记录下标校验线路/集存在** → 以最新详情元信息（缺则回退记录快照）调 `onStart` → `playerController.start` + 导航；续播位置由 PlayerController 再按记录恢复 | `PlaybackResumeController.kt:57-94`；`FreeTvNavHost.kt:109-114` |
| 投屏 | `notifyCastMedia` 把 `PlaybackUrls.resolve` 后的地址交给 `CastController.onMediaChanged`；直投把该地址原样推给电视；中转经 `LocalRelayProxy.proxyUrlFor` 换成本机代理地址再推；代理上游带浏览器 UA + 以播放源 origin 为值的 Referer，m3u8 重写全部 URI 为代理地址 | `PlayerController.kt:786-798`；`CastController.kt:79-92,103-150`；`LocalRelayProxy.kt:29-46,343-386,415-429` |
| 收藏 | 搜索卡片：当前打开条目（未过滤=默认源，过滤=过滤源）的 `api+vodId`；详情：当前选中源的 `api+vodId` + 详情快照；同片多源各自独立 | `ui/favorites/FavoriteMapping.kt:13-40`；`SearchScreen.kt:816-824`；`DetailScreen.kt:149` |
| 源偏好 | 以 `api` 为键的启用/排序；禁用源不参与搜索、不进过滤条 | `SourcePreferences.kt:18-75`；`SourceSettingsController.kt:100-116` |

---

## 5. 已知缺口 / 可疑点（区分「代码确认」与「实测/推测」）

### 5.1 实测已确认：源侧/环境问题（客户端修不了，只能展示与引导）

依据 `cms-protocol.md` §1（28 源实测，2026-12-18，直连 + 系统代理复核）：

| 类别 | 数量 | 源 | 在 FreeTV 中的表现 |
|---|---|---|---|
| 正常返回匹配结果 | 8/28 | 360zy、ffzyapi、jinyingzy、ukuapi88、guangsuapi、haohuazy、bdzy1（包装）、lovedan（包装） | 成功有结果 |
| 合法 JSON 但忽略关键词 | 1/28 | `zuida.xyz` | 成功 20 条无关条目 → 被标「疑似搜索不可用」；默认精确匹配包含过滤后不展示 |
| 200 非 JSON | 2/28 | `wolongzyw`（反爬 HTML）、`p2100`（body=`closed`） | 主+旧契约各 1 次请求后 `ParseError` |
| HTTP 403 | 1/28 | `wujinzy`（Cloudflare） | `HttpError` |
| 网络层不可达（超时/重置/TLS EOF/代理 502/DNS） | 16/28 | iqiyizyapi、dbzy、mtzy、ikunzy、dyttzyapi、maoyanzy、lzcaiji、jszyapi、moduzy、bfzy、xinlang、wwzy、subozy、hongniuzy、moduapi、ryzyw | `Timeout`（8s 协程超时）或 `NetworkError` |

- 封面图床：豆瓣 `*.doubanio.com` 无 Referer 418 → 已修（`ImageRequestHeaders.kt`）；`web.feifeiacc.vip`、`ok.zuidapic.com`、`ddmf.net` 连接重置、`p.lzp261118.com` 超时 → 属网络/图床不可达，带什么头都失败（`cms-protocol.md` §4），表现为占位图或封面候选回退后占位。
- 结论：**「28 源仅 8 个出结果」主要是源清单与网络路径问题**，换客户端协议不会改变；ADR-0004 也明确「死源与网络不可达不是客户端代码能修的，另开 issue 跟进」（ADR-0004 Considered Options）。

### 5.2 代码确认的行为缺口（可能阻止「正常出搜索结果和集数」或造成误判）

| # | 缺口 | 影响 | 证据 |
|---|---|---|---|
| G1 | 第 1 页 8s 预算被主契约 + 旧契约回退共用 | 慢源（如 haohuazy 实测 ~4.8s）在主契约返回空/不可解析后，旧契约几乎无剩余时间 → 误报 `Timeout` | `SearchRepository.kt:139-140,200-210` |
| G2 | 配置拉取无协程超时 | 配置宿主慢时冷启动最长受 OkHttp 10s 读超时拖住（无 8s 级快速失败） | `SourceConfigRepository.kt:54`；`OkHttpSourceApi.kt:22` |
| G3 | 配置缓存不按 URL 区分，换 URL 后刷新失败静默回退旧 URL 源 | 用户以为切了配置实际仍是旧源；`error=null` 无提示 | `SourceConfigRepository.kt:44-70`；`ConfigController.kt:54-79` |
| G4 | 无字符集兜底/去 BOM/trim | GBK 等非 UTF-8 响应（缺 charset 时按 UTF-8 解码）会乱码或 `ParseError`；带 UTF-8 BOM 的 JSON 是否被 kotlinx 接受**需实测**（代码未去 BOM） | `OkHttpSourceApi.kt:39`；`SearchRepository.kt:312`；`DetailRepository.kt:118` |
| G5 | `/share/<id>` 无播放兜底，且默认选中第 0 线路 | `ffzyapi`、`ukuapi88` 第一线路是 `/share/` HTML：默认进播放/投屏直接失败，需用户手动切到 `ffm3u8`/`ukm3u8`；`/play/<id>` 仅覆盖 kuktxu/gsuus/hhuus 家族经验（`/play/` 大小写敏感、仅单段路径） | `PlaybackUrls.kt:13-34`；`DetailController.kt:268`；`cms-protocol.md` §7.3 |
| G6 | 续播只校验线路/集下标存在，不比对 `lineName`/`episodeName` | 源侧线路或集顺序调整后，从历史/继续观看续播会播到**另一条线路/另一集**（位置恢复因集名不同而回 0，但起点已错） | `PlaybackResumeController.kt:79-82`；`PlayProgress.kt:65-71` |
| G7 | `集名$url` 分支不校验 URL scheme | 相对地址/脏地址会成为分集，播放时才失败 | `PlayLines.kt:149-159` |
| G8 | 「精确匹配」= 包含过滤，且按卡片 `title`（首个非空片名）判定 | 语义不符预期；多源片名不一致时可能过滤掉实际相关卡片 | `SearchRelevance.kt:94-96`；`SearchAggregation.kt:242-243` |
| G9 | `defaultEntry` 不看 `hasDetail` | 集数最多的源 `vod_id` 为空时整张卡片不可点（含其他有 id 的源也无法从卡片进入，只能切源过滤条） | `SearchAggregation.kt:77-80,96-115`；`SearchScreen.kt:816-824` |
| G10 | 搜索并发无上限、无自动退避重试 | 28 源 × 最多 3 页同时打，弱网下相互挤占；一次失败只能手动单源重试 | `SearchRepository.kt:82-88,163-188`；`SearchController.kt:292-308` |
| G11 | `searching` 等全部后续页结束才置 false；`finished` 在第 1 页返回即 true | 第 1 页全返回后进度条仍转、搜索按钮仍禁用（最长再等 8s） | `SearchController.kt:246-259`；`SearchModels.kt:84-85` |
| G12 | 搜索缓存 10 分钟进程内，不随配置刷新/手动刷新失效 | 10 分钟内重复搜同一关键词拿旧结果（含已下架/新增集数不可见）；进程重建丢失 | `SearchRepository.kt:270-289,378` |
| G13 | 配置/收藏/记录/源偏好全部以 `api` 字符串为身份 | 换配置 URL 后 api 变化：源偏好失效（新源默认启用）、收藏与播放记录 `SourceMissing`、继续观看不可用 | `SourcePreferences.kt:18-29`；`Favorite.kt:18-21`；`PlaybackResumeController.kt:68` |
| G14 | `PlaySource.detail` 解析后无任何消费方 | 该字段对行为零影响（可能让配置作者误以为会用于 Referer/详情页）；中转代理的 Referer 是播放流 origin，不是 `detail` | `SourceConfig.kt:13`；`SourceConfigParser.kt:45-47`；`LocalRelayProxy.kt:357` |
| G15 | 无 `code`/`list` 语义校验 | `{"code":0,...}` 或 `list` 缺失被当成功空结果；不区分「源协议异常」与「正常空」 | `SearchRepository.kt:317-319`；`DetailRepository.kt:120-123` |
| G16 | 聚合键仅「规整片名 + 年份」 | 同名同年不同类型（电影/剧/动漫/综艺）被并成一张卡，默认源按集数最大可能选错类型 | `SearchAggregation.kt:155-159,77-80` |
| G17 | 后续页 `pagecount` 取自第 1 页，上限 3 页；第 4 页以后结果不可见 | 长尾结果（如关键词命中 >60 条）被截断；第 1 页 `pagecount` 虚高时多抓 2 页 | `SearchRepository.kt:163-166,394` |
| G18 | 搜索历史/精确匹配偏好/缓存等只在进程内或本地，无跨设备；无源体检/自动禁用死源 | 28 源中 16 个不可达仍每次全量并发，白耗 8s | ADR-0004 Consequences；`SearchRepository.kt:82-88` |

### 5.3 推测/需实测验证（不是代码直接证明）

- **BOM 响应**：kotlinx.serialization 对前导 `\uFEFF` 的处理未在仓内测试；若抛异常则表现为 `ParseError`，若接受则仅首字段受影响。28 源样本均为无 BOM UTF-8（`cms-protocol.md` §3、§6），未观察到。
- **TLS 失败细分**：16 个不可达源里 `SSLEOFError`/`ConnectionReset` 在 OkHttp 上分别落为 `SSLException`/`IOException`，均归 `NetworkError`；无法从错误分类区分「源站 TLS 配置问题」与「本机网络/代理问题」。
- **`/play/<id>` 家族泛化**：`PlaybackUrls` 只按 `kuktxu/gsuus/hhuus` 实测归纳；其他配置源的 `/play/<id>` 若 HLS 不在 `<原地址>/index.m3u8`，会 404 → 播放失败（需逐源实测）。
- **`/share/<id>` 页面解析**：实测 ffzy `/share/<id>` 页 JS 内含带签名的 m3u8，当前完全未解析（也未尝试）；是否需要实现取决于是否要把 `/share/` 线路救活。
- **`zuida` 类源的精确匹配后果**：默认精确匹配开启时其 20 条无关结果会被包含过滤全部滤掉；关闭后它们会以模糊分 20–40 出现在列表底部——这是按代码推演，未在真机逐项核对。
- **Coil 图片超时**：Coil 2.7 默认 OkHttp 客户端 10s 级超时；慢图床的失败表现为占位图/回退，未做专项计时。

---

## 6. 测试覆盖

### 6.1 相关单测清单（`@Test` 数为实测统计）

| 文件 | `@Test` | 覆盖重点 |
|---|---|---|
| `data/config/SourceConfigParserTest.kt` | 5 | 正常解析 `cache_time`/`api_site`；缺字段宽容；无可用 api 跳过；`api_site` 缺失/错型→空；非对象根抛 `SourceConfigException` |
| `data/config/SourceConfigRepositoryTest.kt` | 7 | 无缓存冷启动拉推荐 URL 并缓存；`cache_time` 内用缓存；过期重拉；失败静默回退缓存；无缓存失败报错；手动刷新强制拉取；自定义 URL 覆盖 |
| `data/config/SourcePreferencesTest.kt` | 6 | 默认启用、排序追加、只接受已配置 api、移动/边界物化 |
| `data/source/CmsUrlsTest.kt` | 9 | 普通/已有查询/尾斜杠/`?url=` 包装源内层合并与编码、搜索与旧契约 URL |
| `data/source/CoverUrlTest.kt` | 15 | 绝对/协议相对/相对路径/脏值/非 http scheme/双斜杠路径 |
| `data/source/ImageRequestHeadersTest.kt` | 4 | UA/Accept 统一、豆瓣子域 Referer、其他域不加 Referer、不修改原请求 |
| `data/source/OkHttpSourceApiTest.kt` | 3 | 实际发出的 UA/Accept 头（MockWebServer 类本地服务）；非 2xx 抛 `HttpStatusException`；超时取消在途请求 |
| `data/source/SourceApiTest.kt` | 2 | `ScriptedSourceApi` 自身契约 |
| `data/search/SearchRepositoryTest.kt` | 22 | 并发与按源分组、渐进快照、单源失败隔离、四类失败分类、慢源超时、全空、脏字段、关键词编码、空关键词/无源、旧契约回退（空/不可解析）、回退仍失败、旧契约空成功、网络失败不回退、单源重试（只打该源第 1 页/仍失败保留原因/空关键词不发请求/取消传播）、包装源、取消传播 |
| `data/search/SearchRepositoryPagingAndCacheTest.kt` | 9 | 多页并发按页码合并 + 跨页 `vod_id` 去重、`pagecount=1` 不抓后续页、后续页失败/超时忽略、旧契约不触发分页、TTL 内命中/过期重拉、成功空结果缓存而失败不缓存、失败后续页重试重抓、重试原位替换含全部页 |
| `data/search/SearchMovieParsingTest.kt` | 10 | `vod_id`/`vod_year`/`vod_remarks`/集数、仅四位年份、缺片名跳过、非 m3u8 `/play/` 计为可播、封面按 api origin 规整、旧契约封面规整、0 集条目过滤且不标失败、全 0 集=成功空、旧契约全 0 集仍成功空、缺 play 字段→空集被过滤 |
| `data/search/SearchAggregationTest.kt` | 14 | 规整片名/年份、键、配置顺序、同源去重、字段合并、默认源（集数最大/并列配置序）、封面候选、无年份并入/独立、过滤、候选交接 |
| `data/search/SearchAggregateTest.kt` | 3 | `SearchAggregate.failedGroups`/`withSourceResult` 原位替换 |
| `data/search/SearchRelevanceTest.kt` | 17 | 评分档位（精确/前缀/包含/模糊）、编辑距离、年份加分与边界、精确过滤、排序与稳定、空查询 |
| `data/detail/DetailRepositoryTest.kt` | 26 | 主契约解析标题/封面/简介/线路、年份/分类/备注、缺字段为 null、HTML 剥离、封面规整、无 play_url 不可播、脏 play_url 仍加载、裸 URL/非扩展名可播、主空 list/`vod_id` 不匹配/缺标题/非法 JSON/网络失败/超时均回退 `ac=detail`、字符串 `vod_id`、缺/非 1 `code` 接受、回退仍不匹配/双空/双失败/双超时/全脏失败、已有查询串、包装源、id 编码 |
| `data/detail/PlayUrlParserTest.kt` | 21 | 真实 CMS 形状（`vod_play_from` + `vod_play_url`）、`###` 分隔、内嵌线路名、裸 URL 分集（含 ukuapi88 样本）、单集电影、脏段/空段、`$` 在 URL 中、`/play/`、`/share/`、自动命名、线路名缺失/纯分隔符丢弃、多余段忽略 |
| `ui/search/SearchControllerTest.kt` | 10 | 失败可见与单源重试恢复、重试仍失败、重试中状态、新搜索取消重试、迟到重试丢弃、进度、失败源不可过滤、无源、全失败、重试忽略条件 |
| `ui/search/SearchControllerAggregationTest.kt` | 2 | 配置顺序聚合卡片 + 过滤打开条目；重试恢复重建卡片与候选 |
| `ui/search/SearchControllerExactMatchTest.kt` | 7 | 默认开启过滤无关卡片、关闭立即生效并持久化、重启恢复、迟到读取不覆盖、读写失败降级、重复搜索沿用选择、过滤+精确匹配组合 |
| `ui/search/SearchControllerClearTest.kt` | 3 | 清空搜索/取消在途/保留历史与偏好 |
| `ui/search/SearchControllerSearchHistoryTest.kt` | 13 | 历史记录/去重置顶/上限/删除/清空/持久化串行与失败容忍 |
| `ui/search/SearchUiStateSourceStatusTest.kt` | 4 | 空结果源排除失败与非空；疑似不可用（非空且整页 0 命中）；规整匹配；空关键词不标疑似 |
| `ui/search/SearchConfigStatusTest.kt` | 5 | Ready/Error/NoSources/Loading 优先级 |
| `ui/detail/DetailControllerTest.kt` | 13 | 打开/切源/缓存/重试/代次防迟到/线路同名集保持/集越界/候选去重/失败只影响当前源 |
| `ui/detail/DetailScreenStateTest.kt` | 5 | 路由源缺失/状态不匹配/错误>内容>加载>空 |
| `ui/detail/DetailMetadataTest.kt`、`EpisodeRangesTest.kt` | 4 + 8 | 元信息顺序、50 集分页边界 |
| `ui/components/PosterFallbackStateTest.kt` | 4 | 候选去重去空、无封面直接占位、单封面延迟重试一次后放弃、延迟可配 |
| `ui/config/SourceSettingsControllerTest.kt` | 8 | 源启用/排序/合并偏好/持久化 |
| `ui/history/ContinueWatchingTest.kt`、`ContinueWatchingControllerTest.kt` | 4 + 8 | 继续观看筛选排序、续播结果映射、刷新、取消传播 |
| `ui/player/PlaybackUrlsTest.kt` | 6 | `/play/<id>` 追加 `/index.m3u8`、已有扩展名/`/share/`/非 http 原样、尾斜杠/查询保留 |
| `ui/player/PlaybackResumeControllerTest.kt` | 14 | 续播校验顺序（RecordInvalid/SourceMissing/SourceDisabled/DetailFailed/RecordInvalid 下标）、元信息回退、成功回调 |
| `ui/player/PlayerControllerTest.kt`、`PlayerControllerPlaybackRecordTest.kt` | 42 + 24 | 播放状态机、续播 seek、记录保存/完成阈值/节流/失败容忍、投屏共存 |
| `data/user/PlayProgressTest.kt`、`PlayRecordPersistenceTest.kt`、`FavoritePersistenceTest.kt`、`ExactMatchPreferenceTest.kt`、`SourcePreferencePersistenceTest.kt` 等 | 23+17+9+8+8+… | 用户数据契约、清洗、持久化 |

### 6.2 夹具形态

- **无独立夹具文件**：`app/src/test` 下无 `resources/`、无 `.json` 样本；全部响应 JSON 以内联字符串/`"""…"""` 写在测试类私有 `entry()/page()/searchResponse()/detailResponse()` 中（例：`data/search/SearchRepositoryPagingAndCacheTest.kt:26-38`；`data/detail/DetailRepositoryTest.kt:33-71`）。
- **网络假体**：`ScriptedSourceApi`（按 URL 查表、脚本化失败/延迟、记录调用 URL 与最大并发，`data/source/ScriptedSourceApi.kt`）；`SearchControllerTestSupport.kt`（49 行，无 `@Test`）；`data/user/FakeSharedPreferences.kt`（116 行，无 `@Test`）；`OkHttpSourceApiTest` 用真实本地 HTTP 服务验证头与非 2xx/取消。
- **实测数据未入库**：issue #9 的原始响应/脚本在临时目录（`cms-protocol.md` §9），仓内没有 28 源真实 JSON 夹具，因此单测无法回归「真实脏源」形态（如反爬 HTML、`closed`、BOM、GBK、`/share/` 页面）。

### 6.3 测试缺口（对照本次关注点）

- 无测试覆盖：换 URL 后缓存仍命中旧 URL 的 `rawJson`（G3）；BOM/GBK 响应（G4）；`/share/<id>` 播放行为（G5，仅 `PlaybackUrlsTest` 断言原样返回）；续播线路/集名与下标错位（G6）；`集名$相对地址`（G7）；`defaultEntry` 缺 `vod_id` 时整卡禁用（G9）；搜索并发上限/耗时（G10）；后续页超过 3 页截断（G17）。
- 有测试但只测「当前实现口径」：精确匹配（测的是包含语义）、疑似不可用（测的是整页 0 命中）、缓存 TTL（测的是进程内假时钟）。

---

## 7. 关键文件索引

| 主题 | 文件 |
|---|---|
| 配置模型/解析/仓库/偏好 | `data/config/SourceConfig.kt`、`SourceConfigParser.kt`、`SourceConfigRepository.kt`、`ConfigStore.kt`、`SharedPrefsConfigStore.kt`、`InMemoryConfigStore.kt`、`RecommendedConfig.kt`、`SourcePreferences.kt` |
| 请求层 | `data/source/SourceApi.kt`、`OkHttpSourceApi.kt`、`CmsUrls.kt`、`CoverUrl.kt`、`ImageRequestHeaders.kt`、`HttpStatusException.kt`、`ScriptedSourceApi.kt` |
| 搜索/聚合/排序 | `data/search/SearchRepository.kt`、`SearchModels.kt`、`SearchAggregation.kt`、`SearchRelevance.kt`、`ui/search/SearchController.kt`、`SearchConfigStatus.kt` |
| 详情/选集 | `data/detail/DetailRepository.kt`、`PlayLines.kt`、`ui/detail/DetailController.kt`、`DetailPresentation.kt` |
| 播放/续播/投屏耦合 | `ui/player/PlayerController.kt`、`PlaybackUrls.kt`、`PlaybackResumeController.kt`、`PlaybackMovieInfo.kt`、`ui/navigation/FreeTvNavHost.kt`、`ui/cast/CastController.kt`、`data/cast/LocalRelayProxy.kt` |
| 用户数据标识映射 | `data/user/Favorite.kt`、`PlayRecord.kt`、`PlayProgress.kt`、`UserData.kt`、`SearchHistory.kt`、`ui/favorites/FavoriteMapping.kt`、`ui/history/ContinueWatchingController.kt` |
| 入口与装配 | `MainActivity.kt`、`FreeTvApplication.kt`、`ui/config/ConfigController.kt`、`SourceSettingsController.kt`、`ui/screens/SearchScreen.kt`、`DetailScreen.kt`、`ui/components/PosterImage.kt`、`PosterFallback.kt` |
| 依据文档 | `docs/adr/0004-search-paging-cache-year-merge-cover-fallback.md`；`origin/research/cms-protocol:docs/research/cms-protocol.md`；`origin/research/freetv-inventory:docs/research/freetv-inventory.md` |
