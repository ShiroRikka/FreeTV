# MoonTVPlus 的 CMS 采集源（jin18 类）处理链路调研

- 对象：`mtvpls/MoonTVPlus`（main @ `a9f0879791e895b24bf1f8baca0b8ae1cca4fac9`，2026-12-02）
- 对照：`hafrey1/LunaTV-config` 的 `jin18.json`（main @ `8993e6640eb7a79982d042fbb33fb2c976e963d5`，2026-12-17；28 个站点，字段只有 `name/api/detail` + 顶层 `cache_time`）
- 方法：`gh api` 逐文件读源码（tarball 下载过慢，未依赖全文检索；个别调用点用 GitHub code search 核对）。下文「源码确认」指在下列文件与行号中直接看到；「推测」指依赖上游返回值或未逐行核对的推断。
- 范围：只覆盖「CMS 源 → 搜索 → 详情 → 播放地址 → 图片/代理」主链路；弹幕、超分、评论、音乐/漫画、源脚本、TVBox 桥接细节不展开。

---

## 0. 结论速览

1. **配置模型**：`{cache_time, api_site:{key:{name, api, detail?}}}` 结构被 `ConfigFileStruct` 原样接收（`src/lib/config.ts:43-58`），jin18.json 可直接贴进后台「配置文件」或 `INIT_CONFIG` / `CONFIG_SUBSCRIPTION_URL`（Base58）；**字段兼容**。运行时额外叠加 `disabled / proxyMode / weight / from / special` 等管理字段（`src/lib/admin.types.ts:123-134`）。没有「每源分类/分组」；（源码确认）
2. **兼容性陷阱（最重要）**：jin18 每个站点都带 `detail`（站点主页 URL）。`getDetailFromApi` 看到 `apiSite.detail` 非空就**不走 JSON 详情 API**，改为抓 `detail + /index.php/vod/detail/id/{id}.html` 并用正则从 HTML 抠 m3u8（`src/lib/downstream.ts:209-211, 381-462`）。不过主站播放页走的是 `/api/source-detail` → `getDetailFromApiV2`（**忽略 detail，始终用 `?ac=videolist&ids=`**），`/api/detail` 这条旧路由才走 HTML 分支（`src/app/api/source-detail/route.ts:1269-1279`、`src/app/api/detail/route.ts:264`、`src/lib/fetchVideoDetail.ts:44`）。（源码确认行为；对 jin18 各站 HTML 是否可抠出链接为推测——大概率失败，见 §3.4）
3. **搜索**：`{api}?ac=videolist&wd={q}`，翻页 `&pg={n}`；仅 UA(Chrome 122)+`Accept: application/json`，无 Referer、无重试、无并发/限流；每页 8s 超时、路由级每源 20s 竞速；最多 `min(pagecount, SearchDownstreamMaxPage=5)` 页，2..N 页并发拉取后追加。（源码确认）
4. **搜索解析只认 `.m3u8` 结尾**：`vod_play_url` 按 `$$$` → `#` → `$` 拆，只有 `title$url` 且 `url.endsWith('.m3u8')`（**区分大小写、带 query 的 `.m3u8?sign=` 会失败**）才收；每个 `$$$` 组里取集数最多的一组（忽略 `vod_play_from`）；集数为 0 的结果直接丢弃。（源码确认，`downstream.ts:79-126`）
5. **详情**：`{api}?ac=videolist&ids={id}`（**从不使用 `ac=detail`**，全仓库仅 Emby 代理路由一处注释提到 `ac=detail`）；`id` 校验 `/^[\w-]+$/`；10s 超时；解析规则与搜索相同；若解析不到 m3u8 再用 `vod_content` 里的 m3u8 正则兜底。大整数 `vod_id` 用 `parseJsonLosslessIntegers` 保精度（`src/lib/json.ts`）。（源码确认）
6. **非直链播放页**（`/play/<id>-1-1.html`、网盘分享等）：没有解析器、没有 WebView/iframe、没有外部播放器桥接；在 `endsWith('.m3u8')` 处即被丢弃。搜索阶段无可用地址→整条结果过滤；详情阶段返回 `episodes: []`；播放页换源时报「该播放源没有可播放的剧集」（`src/app/play/page.tsx:6616-6617`）。（源码确认）
7. **图片**：`vod_pic` 原样返回；前端 `processImageUrl` 只对 `doubanio.com` / `image.tmdb.org` / bangumi 域名套代理，**CMS 封面不经过 `/api/image-proxy`，由浏览器直连源站**；搜索卡片用 `ProxyImage`（无 `referrerPolicy`），`VideoCard` 用 `next/image referrerPolicy='no-referrer'`。`/api/image-proxy` 请求头为固定 UA + `Referer: https://movie.douban.com/`（bangumi 图用 `https://bgm.tv/`），响应缓存半年；该路由**未做 SSRF 校验**。（源码确认）
8. **防盗链/代理**：默认不开 `proxyMode` → 播放器直连 m3u8/分片，遇 CORS 时前端给「使用代理播放」按钮，转入 `/api/proxy-m3u8?source=directplay` 并把域名记进 localStorage；源级 `proxyMode=true` → 走 `/api/proxy/vod/m3u8` → 重写为 `/api/proxy/vod/segment|key`，Cookie/自定义头一概不带，固定 UA + `Referer: 目标URL自身`。所有代理路由都做 DNS 级 SSRF 拦截，响应统一 `Access-Control-Allow-Origin: *`。（源码确认）
9. **健康/失败**：搜索失败静默为 `[]`（流式接口发 `source_error` 事件）；**无重试、无熔断、无自动禁用、无持久化健康分**；只有 403 与超时进入 10 分钟内存负缓存，空结果不缓存。后台「有效性检测」是**手动一次性**的流式验证（`?ac=videolist&wd=<关键词>`，10s，标题包含关键词才算 valid），可一键批量禁用 invalid / no_results；权重 0-100 参与搜索排序与播放页兜底。真实「测速/线路优选」发生在播放页（跨源/多线路，媒体测速 6s，全失败回退权重最高源）。`cache_time` 只影响 HTTP `Cache-Control`，不驱动源配置刷新；配置刷新靠重启/`/api/admin/reload`/cron 拉订阅。（源码确认）
10. **jin18 直接可用的部分**：`cache_time`、`api_site.<key>.{name, api}`（搜索/详情 JSON 链路可用）。**注意**：`api_site.<key>.detail` 会在旧 `/api/detail` 路由与 `fetchVideoDetail` 之外的调用上触发 HTML 抓取分支（V2 不受影响）；`cache_time` 在首次初始化后从配置文件再改不会生效（`refineConfig` 不更新 `SiteInterfaceCacheTime`，见 §6.4）。

---

## 1. 源配置模型与 jin18 兼容性

### 1.1 配置文件结构（源码确认）

`src/lib/config.ts:43-58`
```ts
interface ConfigFileStruct {
  cache_time?: number;
  api_site?: { [key: string]: ApiSite };
  custom_category?: { name?: string; type: 'movie' | 'tv'; query: string }[];
  lives?: { [key: string]: LiveCfg };
  special_source_apis?: string[];
  specialSourceApis?: string[];
}
```
`ApiSite`（`config.ts:28-34`）：`{ key: string; api: string; name: string; detail?: string; proxyMode?: boolean }`。注意配置文件里 `key` 来自对象键名（`Object.entries(cfgFile.api_site)`，`config.ts:414`），不是对象内字段。

`custom_category` 是豆瓣探索页的自定义分类（`type+query`），**与采集源分组无关**；对 CMS 源没有任何分类/分组/标签模型。

### 1.2 源从哪里来（四条来源 + 管理端叠加）

| 来源 | 位置/机制 | 说明 |
|---|---|---|
| 配置文件文本 `ConfigFile.api_site` | 后台 `POST /api/admin/config_file`（`src/app/api/admin/config_file/route.ts:70-94`），仅站长可写；写后 `refineConfig` 合并并落库 | 主要入口；README:428-459 给出示例 |
| 环境变量 `INIT_CONFIG`（JSON） | `src/lib/config.ts:280-281` | 仅初始化时用；`getInitConfig` 解析后把 `api_site` 压入 `SourceConfig`（`config.ts:414-423`） |
| 环境变量 `CONFIG_SUBSCRIPTION_URL`（Base58 文本） | `config.ts:261-277`；拉取走 `fetchConfigSubscription`（`src/lib/config-subscription.ts:23-39`，Node 下 `safeFetch`+`HttpsProxyAgent`，15s/30s 超时） | 优先于 `INIT_CONFIG`；后台「配置订阅」拉取同样 base58 解码（`src/app/api/admin/config_subscription/fetch/route.ts:47-58`） |
| 管理端自定义源 | `POST /api/admin/source` action `add`（`src/app/api/admin/source/route.ts:93-133`）：只收 `key,name,api,detail`，`from:'custom'`、`disabled:false` | key 禁止 `openlist/xiaoya/emby*` 与 `tvbox:` 前缀（同文件 106-125）；无 URL 格式校验 |

合并规则 `refineConfig`（`config.ts:103-147`）：文件里的源**覆盖**同 key 条目的 `name/api/detail` 并置 `from:'config'`；文件里没有的条目置 `from:'custom'`（保留）；`from:'config'` 的源在后台不可编辑（`admin/source/route.ts:135-154`）。`SpecialSourceApis` 只保留在已知 source keys 内的项（`config.ts:149-159`）。

### 1.3 运行期 `SourceConfig` 字段与开关（源码确认）

`src/lib/admin.types.ts:123-134`
```ts
SpecialSourceApis?: string[];
VideoSourceOrder?: string[];
SourceConfig: {
  key: string; name: string; api: string; detail?: string;
  from: 'config' | 'custom'; disabled?: boolean;
  proxyMode?: boolean; // 启用后由服务器代理 m3u8 和 ts 分片
  weight?: number;     // 排序和优选评分，默认 0，范围 0-100
}[];
```
- **启用/禁用**：`disabled`；`getAvailableApiSites` 只返回 `!s.disabled` 的源（`config.ts:1309-1320`）。管理端 `disable/enable/batch_disable/batch_enable/delete/batch_delete`（`admin/source/route.ts:31-42`）。
- **特殊源隔离**：`SpecialSourceApis` 命中者只在 `special=1`（`/under` 入口）出现，普通入口看不到；双向隔离（`config.ts:1314-1320`）。
- **排序**：`VideoSourceOrder` 仅决定管理后台列表与 `SourceConfig` 落库顺序（`src/lib/admin-video-sources.ts:38-45, 66-79`）；**搜索排序看 `weight`**（见 §2.6）。
- **权重**：`update_weight` / `batch_update_weights` 校验 0-100 有限数（`admin/source/route.ts:381-458`）；后台另有「一键按推荐值分配权重」的草稿逻辑（`src/app/admin/page.tsx:7497-7535`）。
- **代理开关**：`toggle_proxy_mode` 翻转 `entry.proxyMode`（`admin/source/route.ts:341`），仅 `proxyMode=true` 才允许 `/api/proxy/vod/*` 代理该源（见 §5.2）。
- **按用户收窄**：`getAvailableApiSites(username)` 若用户有 `enabledApis` 或 `tags[].enabledApis`，则只返回交集（`config.ts:1332-1377`）；`localstorage` 模式下不过滤（`config.ts:1326-1330`）；非 V2 用户/查不到用户返回全量（`config.ts:1333-1336, 1379-1380`）。

### 1.4 与 `jin18.json` 的逐字段兼容性

jin18.json 实际内容：`{ "cache_time": 7200, "api_site": { "<域名>": { "name": "🎬...", "api": "https://.../api.php/provide/vod", "detail": "https://..." } } }`，28 个站点，键集合恰为 `{name, api, detail}`。

| jin18 字段 | MoonTVPlus 处理 | 兼容结论 |
|---|---|---|
| `cache_time: 7200` | `cfgFile.cache_time \|\| 7200` → `SiteConfig.SiteInterfaceCacheTime`（`config.ts:305`），`getCacheTime()` 消费（`config.ts:1304-1307`） | 兼容。但仅在首次初始化/`resetConfig` 时读取；之后改配置文件里的 `cache_time` 不会更新该字段（`refineConfig` 不碰 `SiteConfig`；`resetConfig` 见 `config.ts:1284-1301`）（源码确认） |
| `api_site` 键名（如 `iqiyizyapi.com`、`cj.lzcaiji.com`） | 作为 `key` 与 `source` 参数；仅 id 校验 `[\w-]+`（`detail/route.ts:252`、`source-detail/route.ts:1268`）；`script:`/`tvbox:` 前缀才有特殊含义（`source-script.ts:77,693-711`；`tvbox-bridge.shared.ts:140-142`） | 兼容（带点号没问题） |
| `name`（含 emoji） | 原样作为 `source_name` 下发 | 兼容 |
| `api`（`.../api.php/provide/vod`，无尾斜杠） | 直接字符串拼接 `?ac=videolist&wd=` 等（`downstream.ts:149-150, 213`）；不调用 `normalizeApiBaseUrl`（`config.ts` 的 normalize 只覆盖其它配置项，1154-1271） | 兼容；若用户写成带尾斜杠会出现 `//?ac=`（源码拼接行为确认，上游是否容忍为推测） |
| `detail`（站点主页 URL） | 存入 `SourceConfig.detail`；**`/api/detail`→`getDetailFromApi` 会改走 HTML 抓取**（`downstream.ts:209-211`）；`/api/source-detail`→`getDetailFromApiV2` 与 `fetchVideoDetail`→V2 **忽略 detail** | **部分兼容 / 行为分叉**，见 §3.4 |
| `proxyMode / weight / disabled` | jin18 未提供 → 默认 `undefined`（false / 0 / 启用）；`refineConfig` 覆盖已有条目时只改 `name/api/detail/from`，**不清除**管理端已设的 `proxyMode/weight/disabled`（`config.ts:117-136`） | 兼容（默认直连播放） |

> 源码侧还有一个「从配置文件初始化」的差异：`getInitConfig` 新建源时不写 `weight/proxyMode`（`config.ts:415-422`）；`refineConfig` 新建时写 `disabled:false`（`config.ts:127-134`）。两者字段集合略有出入，但都会在下发时由 `ApiSite` 形态使用。

---

## 2. 搜索链路

### 2.1 入口（源码确认）

- `GET /api/search?q=`：聚合所有源，等全部完成后一次返回（`src/app/api/search/route.ts`）；`FluidSearch`（env `NEXT_PUBLIC_FLUID_SEARCH`，默认 true）由前端决定用哪个接口（`src/components/SearchPageClient.tsx:1360-1370, 1375, 1483`）。
- `GET /api/search/ws?q=`：SSE 流式，每完成一个源发 `source_result` / `source_error`（`src/app/api/search/ws/route.ts:388-460`）；默认走这个（`SearchPageClient.tsx:1375-1440`）。
- `GET /api/search/one?q=&resourceId=`：OrionTV 兼容，单源，且**结果必须 `r.title === query` 精确相等**（`src/app/api/search/one/route.ts:121-122`）。
- 搜索先要求登录 cookie（`search/route.ts:24-28`）。
- 每条独立源（非私有库）都调用同一个 `searchFromApi(site, query)`（`search/route.ts:7`, `ws/route.ts:7`）。

### 2.2 请求构造（源码确认）

`src/lib/config.ts:60-78`
```ts
export const API_CONFIG = {
  search: {
    path: '?ac=videolist&wd=',
    pagePath: '?ac=videolist&wd={query}&pg={page}',
    headers: {
      'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) ... Chrome/122.0.0.0 Safari/537.36',
      Accept: 'application/json',
    },
  },
  detail: {
    path: '?ac=videolist&ids=',
    headers: { 'User-Agent': '... Chrome/122.0.0.0 ...', Accept: 'application/json' },
  },
};
```
- 第一页：`apiSite.api + '?ac=videolist&wd=' + encodeURIComponent(query)`（`downstream.ts:148-150`）。
- 第 n 页：`apiSite.api + '?ac=videolist&wd={encoded}&pg={page}'`（`downstream.ts:170-174`）。
- **不发送 `ac=detail`**；不使用 `ac=list`；没有 `ids` 批量。
- 无 `Referer`、无 `Origin`、无 Cookie、无 `Accept-Language`；**没有用户可配的 UA / 每源头**（`ApiSite` 无 headers 字段）。

### 2.3 超时 / 重试 / 并发 / 限流（源码确认）

| 项 | 搜索 | 详情 |
|---|---|---|
| 单次 fetch 超时 | `AbortController` 8000ms（`downstream.ts:31,44-51`） | 10000ms（`downstream.ts:215-221, 303-309, 387-393`） |
| 路由级兜底 | `Promise.race` 20000ms/源（`search/route.ts:193-203`；`search/ws/route.ts:392-397`） | 无外层 race；失败回 500 JSON（`source-detail/route.ts:1284-1286`、`detail/route.ts:282-286`） |
| 重试 | 无 | 无 |
| 并发 | 所有源 `Promise.all` 同时发；同一源第 2..N 页 `additionalPagePromises` 并行（`downstream.ts:166-194`）；**无并发上限、无按域名限流、无队列** | 每个请求独立 |
| 单源总耗时上界 | 第 1 页 ≤8s + 其余页并行 ≤8s ⇒ 约 16s（小于 20s race） | 10s |

### 2.4 分页（源码确认）

`src/lib/downstream.ts:153-194`
```ts
const firstPageResult = await searchWithCache(apiSite, query, 1, apiUrl, 8000);
const MAX_SEARCH_PAGES: number = config.SiteConfig.SearchDownstreamMaxPage;
const pageCount = pageCountFromFirst || 1;
const pagesToFetch = Math.min(pageCount - 1, MAX_SEARCH_PAGES - 1);
```
- `pagecount` 只从第 1 页响应取（`downstream.ts:128`：`page === 1 ? data.pagecount || 1 : undefined`）；不存在 `pagecount` 即只抓 1 页。
- `SearchDownstreamMaxPage` 初值 `Number(process.env.NEXT_PUBLIC_SEARCH_MAX_PAGE) || 5`（`config.ts:303-304`，README:501 标 1-50、默认 5）；`configSelfCheck` 缺失时补 5（`config.ts:561`）。**后台没有修改它的界面字段**（仅 env）。
- 合并只是按页 2..N 顺序 `results.push(...pageResults)`（`downstream.ts:189-193`），**不重新排序、不去重**。

### 2.5 响应解析、清洗与过滤（源码确认，`downstream.ts:62-126`）

```ts
const data = parseJsonLosslessIntegers<any>(await response.text());
...
const vod_play_url_array = item.vod_play_url.split('$$$');
vod_play_url_array.forEach((url) => {
  const title_url_array = url.split('#');
  title_url_array.forEach((title_url) => {
    const episode_title_url = title_url.split('$');
    if (episode_title_url.length === 2 && episode_title_url[1].endsWith('.m3u8')) {
      matchTitles.push(episode_title_url[0]); matchEpisodes.push(episode_title_url[1]);
    }
  });
  if (matchEpisodes.length > episodes.length) { episodes = matchEpisodes; titles = matchTitles; }
});
```
- **分隔符**：`$$$` 分播放线路组 → `#` 分集 → `$` 分「集名/地址」；要求恰好 2 段（`title$url`）；无 `$$$` 的纯 `#` 列表也能解；无集名的裸 URL 列表（`url#url`，`split('$')` 长度为 1）**全部丢弃**。
- **地址判定**：`endsWith('.m3u8')`，大小写敏感、不容许 `?query`/`#frag` 后缀（`xxx.m3u8?sign=...` 会被丢，属推测性影响，代码行为确定）。只看后缀，不校验其它可播格式。
- **多线路选择**：取「有效 m3u8 集数最多」的 `$$$` 组；相等时保留先出现的；`vod_play_from` **完全不读**（线路名也不保留）。
- **字段映射**：`id = item.vod_id.toString()`（经 lossless 解析，超 `2^53` 的数字字面量保留为字符串，`src/lib/json.ts:1-11, 43-52`）；`title = vod_name.trim().replace(/\s+/g,' ')`；`poster = vod_pic` 原样；`year` 取 `vod_year` 中首个 4 位数字，否则 `'unknown'`；`desc = cleanHtmlTags(vod_content)`；透传 `vod_class/type_name/vod_douban_id/vod_remarks/vod_total`；`proxyMode = apiSite.proxyMode || false`；另附 `source: apiSite.key`、`source_name: apiSite.name`。
- **无可用地址过滤**：`const results = allResults.filter(r => r.episodes.length > 0)`（`downstream.ts:126`）——搜索阶段就丢掉集数为 0 的条目。
- 响应非 OK：403 写 `forbidden` 负缓存，其它非 2xx 直接 `{results: []}`（`downstream.ts:55-60`）；`list` 为空/null 返回空且不写缓存（`downstream.ts:63-71`）。
- 顶层 `code/msg/page/limit/total` 均不使用；不校验 `code`。

### 2.6 去重与排序（源码确认）

- **服务端**：同一源跨页无去重；跨源无去重（同片多源并列返回）。`/api/search` 合并后：补 `weight`（`route.ts:306-309`）→ 黄片过滤（`311-316`，按 `type_name` 命中 `yellowWords`，`DisableYellowFilter` 可关）→ **仅按源 `weight` 降序**稳定排序（`319-323`）。没有相关性分、没有精确匹配加权（那是客户端做的）。
- **WS 接口**：按 `weight` 降序排好源后逐个推送（`ws/route.ts:66-71`），不聚合、不排序结果。
- `/api/search/one`：只保留 `title === query`（`one/route.ts:121-128`）。
- **客户端**（`src/components/SearchPageClient.tsx`）：
  - `exactSearch` 默认 `true`（`:142`），过滤条件为 `title.toLowerCase().includes(query.toLowerCase())`（`:440-452`）；关闭后展示全部。
  - 展示模式「聚合」按 `normalizeTitle(title) - type - year` 分组、无年份结果复制进每个年份组（`:455-520`）。
  - 排序可选项：年份升降序/无排序；同年份时精确匹配在前、再按标题（`:746-800`）；无排序时每批 `sortBatchForNoOrder`：精确匹配优先、年份倒序、未知年份最后（`:338-352`）。
- 播放页换源时的跨源排序：按 `weight` 降序（`play/page.tsx:3380-3385`），并做媒体测速优选（见 §6.3）。

### 2.7 缓存（源码确认）

- **进程内搜索页缓存** `src/lib/search-cache.ts`：key `${sourceKey}::${query.trim()}::${page}`（`search-cache.ts:27-29`）；TTL **固定 10 分钟**（`:15`），上限 1000 条、5 分钟清理一次（`:16-17, 93-128`）；状态 `ok | timeout | forbidden`（`:4`）。
  - 命中 `ok` 直接返回结果+`pageCount`；命中负缓存直接 `{results: []}`（`downstream.ts:34-41`）。
  - **只有这三种状态会写缓存**：成功（`:130`）、403（`:56-58`）、AbortError/超时（`:135-138`）；空结果、其它非 2xx、JSON/网络错误**不缓存**。
  - 与 `cache_time` 无关。
- **HTTP 缓存**：`/api/search` 仅在结果非空时带 `Cache-Control: public, max-age=${cacheTime}, s-maxage=…`（外加 CDN 头，`search/route.ts:325-341`）；空结果返回 `{results:[]}` 且无缓存头（`:327-330`）；`/api/search` 请求无 `q` 时也带 cacheTime（`:35-48`）。`/api/search/one` 同理（`one/route.ts:129-149`）。
- `cacheTime = SiteConfig.SiteInterfaceCacheTime || 7200`（`config.ts:1304-1307`）。

---

## 3. 详情与选集

### 3.1 两个入口、两条解析函数（源码确认）

| 路由 | 调用 | 是否受 `apiSite.detail` 影响 | 谁在用 |
|---|---|---|---|
| `GET /api/source-detail?source=&id=&title=` | `getDetailFromApiV2(apiSite, id)`（`src/app/api/source-detail/route.ts:1268-1279`） | **否**，始终 `?ac=videolist&ids={id}` | 主站/移动 Web 播放页初始化与换源（`src/app/play/page.tsx:5666, 6577`）；`getDetailFromApiV2` 无任何 detail 分支（`downstream.ts:297-379`） |
| `GET /api/detail?id=&source=` | `getDetailFromApi(apiSite, id)`（`src/app/api/detail/route.ts:264`） | **是**：`if (apiSite.detail) return handleSpecialSourceDetail(id, apiSite)`（`downstream.ts:209-211`） | 旧接口/外部兼容；当前前端代码只在注释里提及（code search：`EpisodeSelector.tsx:690`、`play/page.tsx:879,3386` 均为注释）；`tvbox-bridge.server.ts` 的 `/api/detail` 是桥接服务的路径，不是本路由 |
| （服务端其它调用）`fetchVideoDetail` | `getDetailFromApiV2`（`src/lib/fetchVideoDetail.ts:44`） | 否 | 收藏/定时任务等 |

`/api/detail` 与 `/api/source-detail` 末尾均有 id 校验与 `site.key` 查找：
- `if (!/^[\w-]+$/.test(id)) return 400 '无效的视频ID格式'`（`detail/route.ts:252-254`；`source-detail/route.ts:1268-1270`）。没有数字校验，允许字母/下划线/连字符；没有 `ids` 逗号批量。
- `apiSites.find(site => site.key === sourceCode)`，找不到回 400 `'无效的API来源'`（`detail/route.ts:257-262`）。
- 返回前补 `proxyMode: apiSite.proxyMode || false`，并带 `Cache-Control: max-age=${cacheTime}`（`detail/route.ts:266-281`；`source-detail/route.ts:1281-1297`）。

### 3.2 详情请求（`getDetailFromApiV2`，源码确认 `downstream.ts:297-379`）

- URL：`${apiSite.api}?ac=videolist&ids=${id}`（`:301`）；headers 用 `API_CONFIG.detail.headers`（同上 UA+Accept）；`AbortController` 10s（`:303-309`）。
- `!response.ok` 抛 `详情请求失败: {status}`（`:313-315`）；`data.list` 非数组或空抛 `获取到的详情内容无效`（`:319-326`）；只取 `data.list[0]`。
- 播放列表解析与搜索**完全相同**的 `$$$` / `#` / `$` 规则（`:332-353`）；若 `episodes.length === 0` 且 `vod_content` 存在，用 `M3U8_PATTERN = /(https?:\/\/[^"'\s]+?\.m3u8)/g` 从简介里抠 m3u8（`downstream.ts:203, 355-358`），此时 `episodes_titles` 为空。
- 详情接口**不按 `episodes.length` 过滤**：无可用地址时返回 `episodes: []`、`episodes_titles: []`。
- 返回结构字段同搜索（无 `weight`）。

### 3.3 选集名与地址清洗（源码确认）

- 集名取自 `$` 左侧原文，不去空格、不去装饰、不改写（`downstream.ts:344`: `matchTitles.push(episodeTitleUrl[0])`）；集名若含 `$` → `split('$').length > 2` 被丢。
- 地址不做 trim/解码/相对地址补全；仅要求 `endsWith('.m3u8')`。
- 集标题清理、集数识别、过滤规则（`episode-filter.ts`、`episode-title-correction.ts`）都在前端播放页，且属展示层，不改地址。
- `vod_play_from` 仅被 `cms-proxy`（给 TVBox 用）拿来当 `source` 参数（`src/app/api/cms-proxy/route.ts:177, 266-279`），主链路不读。

### 3.4 「detail 存在 → HTML 抓取」分支（源码确认 `downstream.ts:381-462`）

```
GET ${apiSite.detail}/index.php/vod/detail/id/${id}.html     // :385，headers 同 API_CONFIG.detail.headers（UA+Accept JSON），10s
```
- 仅当 `apiSite.key === 'ffzy'` 先用专属正则 `/\$(https?:\/\/…\/\d{8}\/\d+_[a-f0-9]+\/index\.m3u8)/g`（`:404-408`）。
- 否则通用正则 `/\$(https?:\/\/[^"'\s]+?\.m3u8)/g`（`:410-413`）——**要求 m3u8 紧跟在 `$` 之后**（MacCMS 旧模板 `player_data` 风格）。
- 去重 + 去首 `$` + 截断 `(` 之后的内容（`:415-420`）；集名生成为 `'1','2',…`（`:423-425`）。
- 标题取 `<h1>`（`:428`）；简介取 `class="sketch"` 的 div（`:432-435`）；封面取 HTML 中首个 `.jpg`（`:438-439`）；年份取 `>(\d{4})<`（`:442-443`）。
- **推测影响**：jin18 里 `detail` 是站点主页（如 `https://dbzy.tv`），而 API 常在另一子域（如 `https://caiji.dbzy5.com/api.php/provide/vod`）。这条分支把「详情」变成对网页模板的硬编码抓取，且只认 `$...m3u8` 形式；对多数站点最可能的结果是 `episodes: []`、`desc/title` 也为空。由于主站走 `/api/source-detail`（V2），**这条分支只有在调用 `/api/detail` 时才会被触发**；若 FreeTV 想复用本节逻辑，不应让 `detail` 字段劫持 JSON 详情接口。

### 3.5 非直链地址（`/play/<id>-1-1.html` 等播放页）如何处理（源码确认）

- 解析层（搜索/详情/兜底）只接受 `http(s)://…\.m3u8` 结尾的字符串；播放入口（h5/播放页/分享页/flv/mp4 直链）不是 m3u8 就被 `split('$')[1].endsWith('.m3u8')` 丢弃（`downstream.ts:90-95, 340-346`）；详情兜底正则同样只要 m3u8（`:203`）。
- 因此：**没有 H5 播放页解析、没有 m3u8 嗅探加载、没有 WebView、没有外部播放器兜底**（在 `downstream.ts`、`/api/source-detail`、`/api/detail`、播放页中均未找到；播放页只在直链 `directplay` 模式、网盘、OpenList、Emby、TVBox 桥接等路径有其它格式处理，CMS 源不涉及）。
- 下游表现：某条线路全是播放页 → 该 `$$$` 组被忽略；全部组都被忽略 → 搜索结果被 `episodes.length > 0` 过滤掉（用户搜不到该条目）；若绕过搜索直接进详情 → `episodes: []`；播放页换源 `if (!newDetail.episodes?.length) throw new Error('该播放源没有可播放的剧集')`（`play/page.tsx:6616-6617`）；测速优选把空集数记为 `failedResult({reason:'无剧集'})`（`play/page.tsx:3690-3692`）。

---

## 4. 图片（封面）

### 4.1 封面来源与下发（源码确认）

- `poster = item.vod_pic` / `videoDetail.vod_pic`，原样透传，不重写、不校验（`downstream.ts:107, 279, 363`）；特殊 HTML 分支取首个 `.jpg` 绝对地址（`:438-439`）。
- 搜索结果卡片：`<ProxyImage originalSrc={item.poster} .../>`（`src/components/SearchPageClient.tsx:975-984`），`ProxyImage` 渲染普通 `<img>`（`src/components/ProxyImage.tsx:84-93`），**未设 `referrerPolicy`**（浏览器按默认策略发送本站 origin 作 Referer）。
- 搜索卡片/播放页其它封面位置走 `next/image` 并显式 `referrerPolicy='no-referrer'`（`VideoCard.tsx:1127` 附近；`VideoCard.tsx:194-200` 也先 `processImageUrl(actualPoster)`）。

### 4.2 `processImageUrl`：只代理豆瓣 / TMDB / Bangumi（源码确认 `src/lib/utils.ts:574-628`）

```ts
if (originalUrl.startsWith('/api/image-proxy')) return originalUrl;
if (originalUrl.includes('image.tmdb.org')) { ...TMDB 基址替换...; return originalUrl; }
if (isBangumiImageUrl(originalUrl)) { ...bangumi 主/备源... }
if (!originalUrl.includes('doubanio.com')) return originalUrl;   // ← CMS 封面在此直接返回原 URL
const { proxyType, proxyUrl } = getDoubanImageProxyConfig();
return buildDoubanImageUrl(originalUrl, proxyType, proxyUrl);
```
- 豆瓣代理类型（`utils.ts:7-65, 67-111`）：`direct`、`server`（`/api/image-proxy?url=`）、`img3`、`cmliussss-cdn-tencent`（默认，替换为 `img.doubanio.cmliussss.net`）、`cmliussss-cdn-ali`、`custom`；备份代理默认 `server`，主源失败时由 `getDoubanImageFallbackUrl` 切换（`:113-132`，`ProxyImage.tsx:58-79`）。
- **结论**：CMS 源的 `vod_pic` 域名不在以上三类 → 浏览器直连源站，没有站内图片代理、没有加 Referer、没有统一缓存；防盗链图片站若校验 Referer 可能 403（推测，取决于上游）。
- 另外 `VideoCard` 在 `onError` 时还会尝试豆瓣后备（`VideoCard.tsx:1135` 附近 `getDoubanImageFallbackUrl`）。

### 4.3 `/api/image-proxy` 路由细节（源码确认 `src/app/api/image-proxy/route.ts`）

- 入参 `url`（必填）+ `source`（可选，`source=bangumi` 或域名命中 bangumi 规则强制走 bangumi 分支）（`:93-99, 37-51, 57-58`）。
- 请求头（`:59-64`）：
  ```ts
  'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) ... Chrome/121.0.0.0 Safari/537.36',
  Accept: 'image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8',
  Referer: isBangumiImage ? 'https://bgm.tv/' : 'https://movie.douban.com/',
  ```
- 超时：`AbortSignal.timeout(15000)`；bangumi 配了 `BangumiProxy` 时用 `node-fetch + HttpsProxyAgent` 且 30000ms（`:71-88`）。
- 缓存头：`Cache-Control: public, max-age=15720000, s-maxage=15720000`（约半年）+ CDN 头（`:127-130`）；直通 `content-type` 与流（`:111-136`）。
- 未做 SSRF/域名白名单校验：任意 `url` 都会被服务端请求（仅 `url` 非空校验，`:97-99`）；不限制仅豆瓣/BNG（与 `processImageUrl` 的前端约定不同）。
- 同类：`/api/proxy/logo`（直播台标，UA 取直播源 `ua` 否则 `AptvPlayer/1.4.10`，缓存 1 天，`src/app/api/proxy/logo/route.ts:25-48`）；`/api/tvbox-bridge/image` 也被 code search 命中（TVBox 桥接用，未细读）。

---

## 5. 请求头、防盗链、代理与跨域

### 5.1 CMS API 请求头（源码确认）

- 搜索/详情/后台验证：仅 `User-Agent`（Chrome 122）+ `Accept: application/json`，见 §2.2；无 Referer、无 Cookie。
- cms-proxy（给 TVBox/外部客户端的中转）：`User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36`（截断版）+ `Accept: application/json`，15s 超时（`src/app/api/cms-proxy/route.ts:54-64`），且把 `vod_play_url` 中的 m3u8 改写成 `{origin}/api/proxy-m3u8?url=…&source=<vod_play_from>[&token=]`（`:167-178, 219-280`），非 m3u8 原样（`:278-279`）。响应 `Cache-Control: no-cache, no-store, must-revalidate`（`:107`）。
- **没有**每源自定义 Header、Cookie、Referer 配置项（`ApiSite` 无对应字段，`admin/source` 也不收）。

### 5.2 播放地址是否走代理（源码确认）

决策集中在播放页 `src/app/play/page.tsx`（另见外部播放器/下载构造）：

1. 判定是否 m3u8 类：
   ```ts
   const isM3u8 = episodeUrl.toLowerCase().includes('.m3u') || !episodeUrl.toLowerCase().match(/\.(mp4|flv|webm|mkv|avi|mov)(\?.*)?$/);
   ```
   （`:3304, 3698, 4891`）——**.m3u8/.m3u 或「不是常见直链后缀」都算 m3u8 类**。
2. `sourceProxyMode`（来自 `detail.proxyMode`，`:6264, 6455, 6760`）为 true 且 m3u8 类 → 改写为
   `/api/proxy/vod/m3u8?url=<encoded>&source=<sourceKey>`（`:3319-3320, 4893-4895`）。
3. `currentSource === 'directplay'`（「直链播放」入口，非 CMS 源）→ 仅当 `localStorage.directplay_proxy_domains` 记过该域名才走 `/api/proxy-m3u8?url=…&source=directplay[&token]`（`:3306-3311, 2519-2531`）。
4. 非 m3u8 → 「非 m3u8 格式，豁免代理框架，直接播放原始URL」（`:4906-4908`）——但 CMS 源经 `downstream.ts` 过滤后基本只会拿到 m3u8。
5. 默认 `proxyMode=false` 时，m3u8 URL 直接交给 Artplayer/HLS.js 播放（直连）；播放失败且可代理时显示「使用代理播放」按钮：`/api/proxy-m3u8?url=…&source=directplay[&token]`（`:11739-11747`），成功后把域名写入记忆；直链模式另有 CORS 失败回退 `no-cors`（`:915` 注释、`:2079-2081`）。
6. 外部播放器/下载：`externalPlayerAdBlock` 开启时统一改写成 `${origin}/api/proxy-m3u8?url=…&source=${currentSource}[&token]`（`:4945-4953`）；离线下载模式下不代理（`:4946-4947`）。

### 5.3 `/api/proxy/vod/*`（源级 `proxyMode` 专用，源码确认）

| 路由 | 前置校验 | 上游请求头 | 行为 |
|---|---|---|---|
| `/api/proxy/vod/m3u8`（`route.ts:12-104`） | `source` 必填且 `config.SourceConfig` 中该源存在（404）且 `proxyMode` 为真（否则 403 `Proxy mode not enabled for this source`）（`:21-35`）；`validateProxyUrlServerSide`（403）（`:43-47`） | `User-Agent: …Chrome/120.0.0.0…`, `Referer: decodedUrl`（即目标 m3u8 自身）；`cache:'no-cache', redirect:'follow', credentials:'same-origin'`（`:49-57`） | 若响应为 mpegurl/octet-stream 或 URL 含 `.m3u8`：以**重定向后的最终 URL** 为 base 重写（`:65-78`）；非 `#` 行 → `/api/proxy/vod/segment?url=…&source=…`；`EXT-X-MAP` → segment；`EXT-X-KEY` → key；`EXT-X-STREAM-INF` 下一行 → 嵌套 `/api/proxy/vod/m3u8`（`:106-168`）；否则直接透传流（`:81-90`） |
| `/api/proxy/vod/segment`（`route.ts:11-163`） | `source === 'directplay'` 跳过源检查，否则同上 404/403（`:25-40`）；SSRF（`:48-52`） | 固定 UA（Chrome 120）+ `Referer: decodedUrl`（`:54-59`） | 流式转发分片，响应头 `buildProxyStreamHeaders`：`Access-Control-Allow-Origin: *`、`Accept-Ranges: bytes`、透传 `Content-Type`/`Content-Length`（`src/lib/server/proxy-headers.ts:10-25`） |
| `/api/proxy/vod/key`（`route.ts:11-64`） | 源存在 + `proxyMode`（`:25-39`）；SSRF（`:43-47`） | 同上 UA + `Referer: decodedUrl`（`:48-53`） | 透传 key 流（`:58-62`） |

特点：**不带 Cookie、不带自定义头、Referer 固定为目标自身（不是站点主页）**；`buildProxyM3u8Headers` 同样 `ACAO: *`（`proxy-headers.ts:30-39`）。未发现按源配置请求头的入口。

### 5.4 `/api/proxy-m3u8`（外部播放器/广告过滤/直链兜底，源码确认 `src/app/api/proxy-m3u8/route.ts`）

- 入参：`url`、`source`（可选，`directplay` 为直链模式）、`token`、`adblock`（默认开，`=false` 关）、`proxySegments`（`=true` 时把分片也本地代理）（`:17-22`）。
- 鉴权：仅当环境变量 `NEXT_PUBLIC_PROXY_M3U8_TOKEN` 非空时校验 `token`，否则 401（`:24-33`）；**不校验登录态**。
- 强制 SSRF 校验（含 DNS 解析防重绑定，`src/lib/server/ssrf.ts:52-94`），失败 403（`:42-50`）。
- 上游请求头：UA Chrome 120、`Accept: */*`、`Accept-Language: zh-CN,zh;q=0.9,en;q=0.8`、`Accept-Encoding: gzip, deflate, br`、`Referer: ${m3u8Url.protocol}//${m3u8Url.host}/`（**源站根**，`:80-88`）。
- 内容嗅探：Content-Type 白名单（空/`vnd.apple.mpegurl`/`x-mpegurl`/`audio/mpegurl`/`text/*`/`application/json`）；非文本时只有 `source=directplay` 才直接透传二进制（加 `ACAO:*`、去 `X-Frame-Options`/`CSP`），否则 415 + `{fallbackToDirect:true, originalUrl}`（`:97-137`）；正文不以 `#EXT` 开头只告警（`:141-147`）。
- 去广告：`filterAdsFromM3U8Default` 去掉 `#EXT-X-DISCONTINUITY`、以及下一行含 `sponsor|/ad/|/ads/|advert|advertisement|/adjump|redtraffic` 的 `#EXTINF`+URL 对（`:212-263`）；支持后台 `CustomAdFilterCode` 以 `new Function` 执行（`:150-176`，安全面另议）。
- 链接重写（`:271-367`）：相对/绝对地址补全为绝对 → 子 m3u8 改写回 `/api/proxy-m3u8?...`（递归）；`directplay` 或 `proxySegments` 时：分片 → `/api/proxy/vod/segment?source=…`，`EXT-X-KEY` URI → `/api/proxy/vod/segment`（注意不是 key 路由，`:309-311`）。
- 响应：`Content-Type: application/vnd.apple.mpegurl`、`ACAO: *`、`Cache-Control: no-cache`（`:190-196`）；`maxDuration = 60`（`:8`）。
- 该路由**不要求源 `proxyMode`**，任何源（含 CMS）都可用，`source` 只影响去广告策略与递归重写参数。

### 5.5 防盗链 / 跨域 / 混合内容小结（源码确认 + 标注推测）

- **源站防盗链**：MoonTVPlus 没有任何「按源注入 Referer/Cookie/UA」能力；`/api/proxy/vod/*` 用「Referer=目标自身、UA=Chrome120」，`/api/proxy-m3u8` 用「Referer=源站根、UA=Chrome120、各种 Accept」；对要求特定 Referer（如站点首页或播放页）的源大概率仍 403（推测）。
- **跨域**：直连模式下 m3u8/分片需要源站 CORS；HLS.js 走 XHR 受 CORS 限制，`<video src>` 不受（`play/page.tsx:3306-3318` 注释）。失败后走代理；代理响应统一 `ACAO: *`（`proxy-headers.ts`、`proxy-m3u8/route.ts:193`）。
- **混合内容**：后端 `fetch` 由 Node 发起可访问 `http://` 上游；但直连模式下浏览器在 HTTPS 站点加载 `http://` m3u8 会被拦（浏览器混合内容规则，非源码注释，属通用行为推测）。`/api/proxy-m3u8` 未对 http/https 做升级重写。
- **cms-proxy** 用于把本机 CMS 源暴露给 TVBox 客户端（m3u8 改写为 `/api/proxy-m3u8`）；不是主站消费 jin18 的路径。

---

## 6. 源健康与失败处理

### 6.1 搜索/详情失败时的表现（源码确认）

- `/api/search`：`searchFromApi(...)` 外套 `Promise.race(20s)` + `.catch(err => { console.warn('搜索失败…'); return [] })`（`search/route.ts:193-203`）；`searchFromApi` 自身 `catch { return [] }`（`downstream.ts:197-199`）——**空结果与失败对聚合结果无区别，静默**。
- `/api/search/ws`：单源抛错会发送 `{type:'source_error', source, sourceName, error}`（`ws/route.ts:440-459`），前端只把它计入「已完成源数」，不显示错误原因（`SearchPageClient.tsx:1420-1422`）；结果为空发 `source_result` 带 `results: []`。
- 搜索阶段空结果**不写缓存**（`downstream.ts:63-71`）；下一次相同查询会重新请求。
- 详情失败：`/api/source-detail`、`/api/detail` 回 500 JSON（`source-detail/route.ts:1284-1286`、`detail/route.ts:282-286`）；无负缓存、无重试；播放页 `fetchSourceDetail` 捕获后返回 `[]`（`play/page.tsx:5676-5679`）。
- 没有任何「源健康分/失败次数/自动禁用/熔断/退避」逻辑（在 `downstream.ts`、`search-cache.ts`、`search` 路由、`source-detail` 路由、`admin/source` 路由中均未找到；`good` 只看到手动的权重与 `disabled`）。`weight` 是管理员手配值，不由运行时自动调整（源码确认）。

### 6.2 后台「有效性检测」与批量禁用（源码确认）

- 前端入口：视频源管理 `handleValidateSources`，要求输入关键词，打开 `EventSource('/api/admin/source/validate?q=' + keyword)`，初始化每条非 TVBox 桥接源为 `validating`（`src/app/admin/page.tsx:7563-7600`）；状态文案：`valid→搜索正常`、`no_results→无法搜索到结果`、`invalid→连接失败`（`:7626-7629, 7703-7733`）。
- 批量操作目标集合：`invalidSourceKeys`（`status==='invalid'`）、`noResultSourceKeys`（`status==='no_results'`）、`disabledSourceKeys`；提供「禁用…无效/无法搜索源」「启用全部源」等一键按钮（`admin/page.tsx:7143-7160, 8299-8375`）。
- 服务端 `/api/admin/source/validate`（`src/app/api/admin/source/validate/route.ts`）：
  - 取 `config.SourceConfig` 全部源（含 disabled）；每源并发请求 `${site.api}?ac=videolist&wd=<keyword>`，**只抓第 1 页**（`:73-76`）；
  - 10s `AbortController`（`:79-80`），headers 同 `API_CONFIG.search.headers`（`:83-86`）；
  - 非 2xx 抛错 → `source_error`（status `invalid`，`:90-92, 139-156`）；`list` 非空且存在 `vod_name.toLowerCase().includes(keyword)` 的条目 → `valid`，否则 `no_results`（`:97-117`）；
  - SSE 事件：`start{totalSources}` → 每源 `source_result{source,status}` / `source_error{source,status:'invalid'}` → `complete{completedSources}`（`:60-63, 122-176`）。
  - **测速**：该端点不测延迟/速度，只有「能否在 10s 内返回且标题命中」三态；未见定时任务自动调用（`admin/page.tsx` 中只在用户点击时触发；`cron` 路由的 `refreshConfig` 不做有效性检测）。

### 6.3 播放页的线路/源测速与权重兜底（源码确认，仅播放阶段）

- 设置项（localStorage）：`enableOptimization` 默认 `true`（`play/page.tsx:2431-2444`）；`preferStrategy` 默认 `'fast'`；`preferMode` 默认 `'balanced'`（`2461-2483`）。
- `preferBestSource`（`play/page.tsx:3340-3660` 区域）：
  - 仅多源或多线路时执行；`allCurrentSourceLines` 下 TVBox 单线路直接跳过（`:3359-3362`）；非 TVBox 单源直接返回（`:3363`）。
  - 把候选源按 `weight` 降序（`:3380-3385`）；TVBox 桥接源先补详情（并发 4，静默降级）（`:3386-3420`）。
  - 测速：`getVideoResolutionFromM3u8(episodeUrl, 6000)`，日志 `媒体测速超时ms: 6000`（`:3358, 3735-3765`）；`proxyMode` 源先改写为 `/api/proxy/vod/m3u8` 再测（`:3698-3707`）。
  - 结果分类：`hasError`/`unsupported` 不算成功；`successfulResults.length === 0` 时「所有播放源测速都失败，按权重排序」返回 `sortedByWeight[0]`（`:3540-3547`）；权重相同的相对顺序保持（稳定排序）。优选得分还会综合分辨率/速度（`preferMode`）。
  - `SpeedTestError.type`: `timeout`（可达但窗口内拿不到元数据/首片）/`unreachable`（`utils.ts:691-699`）。
- 非 vip/直连模式下，`getVideoResolutionFromM3u8` 对未代理直链会因 CORS 必然失败，代码特意跳过探测（`play/page.tsx:3312-3317`）。
- 结论：**MoonTVPlus 没有面向 CMS 源的主动测速/淘汰**；只有管理员手动检测、手动权重与播放时的临时测速。

### 6.4 配置刷新机制与 `cache_time`（源码确认）

- **配置在内存长期缓存**：`cachedConfig` 进程级变量，`getConfig()` 直接返回内存值（`config.ts:81-82, 456-460`）。
- **手动重载**：站长调用 `GET /api/admin/reload` → `clearConfigCache()`（`admin/reload/route.ts:31-41`；`config.ts:1387-1389`）。
- **保存配置文件**：`POST /api/admin/config_file` 会对 `getConfig()` 返回的同一对象改 `ConfigFile` → `refineConfig(adminConfig)` → `db.saveAdminConfig`（`admin/config_file/route.ts:70-94`），内存对象随之变化；`localstorage` 存储类型下该接口直接 400（`:13-21`）。`admin/source` 的增删改同理作用于内存对象并 `setCachedConfig`/保存。
- **定时刷新**：`/api/cron/[password]` 内 `refreshConfig()`（`src/app/api/cron/[password]/route.ts:234, 284-321`）：仅当 `ConfigSubscribtion.URL && AutoUpdate` 才 `fetchConfigSubscription` → `bs58.decode` → `JSON.parse` 校验 → 写 `ConfigFile`、`LastCheck` → `refineConfig` → `saveAdminConfig`；失败仅 `console.error`。**由外部定时器/平台 cron 调用该端点**（仓库未找到内置调度器；`src/lib/startup/cacheCleanup.ts` 只做缓存清理——未细读）。
- **`cache_time` 的作用域**：只进 `SiteInterfaceCacheTime`（`config.ts:305, 1304-1307`），被搜索/详情/source-detail 的 HTTP `Cache-Control` 使用（§2.7、§3.1）；它**不控制**：源配置拉取间隔、搜索内存缓存 TTL（固定 10 分钟）、有效性检测频率。`refineConfig` 更新 `ConfigFile` 时不会重新读取 `cache_time`（只在 `getInitConfig` 初始化或 `resetConfig` 重跑 `getInitConfig` 时读取，`config.ts:1284-1301`）。后台是否另有 `SiteInterfaceCacheTime` 编辑入口：`admin.types.ts:28` 有字段，但本次未逐行核对 admin 页面里的对应表单项（未验证）。

---

## 7. 对照「FreeTV CMS 源处理规格」时可引用的行为清单

| 主题 | MoonTVPlus 现状（源码确认） | 备注 |
|---|---|---|
| 配置 | `{cache_time, api_site:{key:{name,api,detail}}}` 直接吃；叠加 `disabled/proxyMode/weight` | jin18 零转换可导入 |
| 搜索 URL | `?ac=videolist&wd=<enc>`；翻页 `&pg=n` | 不传 `ac=list`/`ac=detail` |
| 请求头 | 固定 UA(Chrome122)+`Accept: application/json` | 无 Referer/Cookie/按源头，未模拟浏览器 Referer |
| 超时/重试 | 单页 8s、路由 20s；零重试；无限流 | 失败静默 |
| 并发 | 全源 + 多页并发，无上限 | 源很多时对同一 CMS 域名会突发多请求 |
| 分页 | 取第 1 页 `pagecount`，上限 `NEXT_PUBLIC_SEARCH_MAX_PAGE`（默认 5） | 页 2..N 并行追加 |
| 解析 | `$$$`/`#`/`$`；只收 `title$url` 且 `url.endsWith('.m3u8')`；每组取集数最多；忽略 `vod_play_from` | 大小写/query 敏感、裸 URL 丢弃 |
| 空/无地址 | 搜索：`episodes.length===0` 丢弃；详情：返回 `episodes: []` | 非直链播放页不解析 |
| 详情 | `?ac=videolist&ids=<id>`；id `/^[\w-]+$/`；`detail` 字段只在 `/api/detail` 触发 HTML 抓取 | 主路由 V2 不读 detail |
| 大 ID | `parseJsonLosslessIntegers` 防精度丢失 | `json.ts` |
| 图片 | CMS 封面直连；`/api/image-proxy` 只服务豆瓣/Bangumi/TMDB | 源站防盗链无解 |
| 播放代理 | `proxyMode` 按源开；否则直连 + CORS 失败手动代理；所有代理 SSRF 校验、`ACAO:*` | 代理请求头固定，不可配 |
| 健康 | 手动有效性检测 + 手动禁用/权重；播放时 6s 测速优选，全败回退权重最高 | 无自动熔断/定时检测 |
| 缓存 | 搜索页内存 10min（成功/403/超时）；HTTP `cache_time` | 空结果不缓存 |

---

## 8. 未找到 / 未验证

- **未找到**（在已读文件内无对应实现）：
  - `ac=detail` 的使用（全仓库 code search 仅命中 `src/app/api/emby/cms-proxy/[token]/route.ts:101` 的一条注释，非 CMS 主链路）。
  - `vod_play_from` 在 `downstream.ts` 的任何读取；多线路名保留。
  - 非 m3u8 / 播放页（`/play/...html`）解析、WebView/iframe 播放、m3u8 嗅探抓取。
  - 搜索/详情的重试、按域名限流、并发上限、每源自定义请求头/Cookie/Referer。
  - CMS 源的自动健康检查、失败计数、自动禁用、定时测速（`cron` 只刷新订阅配置、直播、收藏/追更等；未读到源健康任务）。
  - CMS 封面走 `/api/image-proxy` 的路径（`processImageUrl` 对非豆瓣/TMDB/Bangumi 直接返回原 URL）。
  - `cache_time` 驱动源配置刷新或作为搜索内存缓存 TTL。
- **未验证**：
  - 各 jin18 站点真实 `pagecount`/`vod_play_url` 形态与 HTML 详情页模板（未对外发包请求，避免依赖外网；「detail 抓取大概率失败」为推测）。
  - 后台是否提供 `SiteInterfaceCacheTime`（`cache_time`）的表单编辑项（只在 `admin.types.ts:28` 与 `config.ts` 见到字段）。
  - Android TV App（`apps/android-tv`）、TV 模式页面（`src/app/tv/*` 仅抽查 `tv/play/page.tsx` 的 `proxyMode` 引用）、TVBox 桥接（`src/lib/tvbox-bridge.server.ts`）与「视频源脚本」（`src/lib/source-script.ts`）只做了入口级浏览，未逐行核对；它们不改变上面 CMS 主链路的结论。
  - `src/app/api/source-detail/route.ts` 前半段（约 1-1250 行，Emby/OpenList/网盘/短剧分支）未逐行精读，仅确认 CMS 分支位置与行为。

---

## 附录：本报告引用的主要文件（均为 `mtvpls/MoonTVPlus@a9f0879`）

- `src/lib/config.ts`（`ApiSite` 28-34；`ConfigFileStruct` 43-58；`API_CONFIG` 60-78；`refineConfig` 103-237；`getInitConfig` 239-454；`getConfig` 456-553；`getCacheTime` 1304-1307；`getAvailableApiSites` 1309-1381）
- `src/lib/downstream.ts`（`searchWithCache` 26-141；`searchFromApi` 143-200；`getDetailFromApi` 205-295；`getDetailFromApiV2` 297-379；`handleSpecialSourceDetail` 381-462）
- `src/lib/search-cache.ts`；`src/lib/json.ts`；`src/lib/url.ts`；`src/lib/utils.ts`（574-689）；`src/lib/fetchVideoDetail.ts`；`src/lib/admin.types.ts`（123-134）；`src/lib/admin-video-sources.ts`；`src/lib/episode-filter.ts`；`src/lib/config-subscription.ts`；`src/lib/server/ssrf.ts`；`src/lib/server/proxy-headers.ts`
- `src/app/api/search/route.ts`；`search/ws/route.ts`；`search/one/route.ts`；`src/app/api/detail/route.ts`；`src/app/api/source-detail/route.ts`（1268-1300）；`src/app/api/image-proxy/route.ts`；`src/app/api/proxy-m3u8/route.ts`；`src/app/api/proxy/vod/{m3u8,segment,key}/route.ts`；`src/app/api/proxy/logo/route.ts`；`src/app/api/cms-proxy/route.ts`
- `src/app/api/admin/source/route.ts`；`admin/source/validate/route.ts`；`admin/config_file/route.ts`；`admin/config_subscription/fetch/route.ts`；`admin/reload/route.ts`；`src/app/api/cron/[password]/route.ts`（284-321）
- 前端：`src/components/SearchPageClient.tsx`；`src/components/ProxyImage.tsx`；`src/components/VideoCard.tsx`；`src/components/EpisodeSelector.tsx`；`src/app/play/page.tsx`；`src/app/admin/page.tsx`（7123-7160, 7563-7660, 8299-8375）
- 文档：`README.md`（428-459, 495-540）；`SOURCE_SCRIPT.md`
