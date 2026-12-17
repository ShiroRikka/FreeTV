# CMS 采集站协议与字段实测（issue #9）

> 实测日期：2026-12-18。配置来源：推荐配置
> `https://gh-proxy.org/github.com/hafrey1/LunaTV-config/raw/refs/heads/main/jin18.json`（本地副本 `.workbuddy/tmp/jin18.json`，28 个源）。
> 关键词：主测「凡人」；补充扫描「修仙 / 爱情 / 2026 / zzzz不存在zzzz」，每源最多 4 页。
> 方法：Python 直连 socket（`http.client` + 不校验证书），并发 12，单请求超时 12–15s；另用系统代理 `HTTP(S)_PROXY` 与 `curl` 复核。未改动主工作区代码。

## 0. 结论摘要（可直接落成规则）

1. **搜索 URL**：`ac=videolist` 与 `ac=list`、不带 `ac` 在 9 个可达源上结果完全一致；统一用 `ac=videolist&wd=<URL 编码>` 即可，`pg=1` 可带可不带（结果相同，仅 `page` 字段类型会从 int 变 str）。末尾 `/` 有无均可。
2. **`api` 自带查询串时不能无脑用 `&` 拼接**：`bdzy1.com` / `lovedan.net` 的 api 是代理包装 `https://pz.v88.qzz.io/?url=<目标api>`，按 FreeTV 现在的 `if (api.contains('?')) '&'` 会拼成 `...vod&ac=videolist&wd=...` → 实测 **404**；必须把 `ac=videolist&wd=...` 合并进 `url=` 里的内层目标地址后再整体百分号编码（或对该包装改用 `?` 追加，实测也可）。修好后两源分别返回 11 / 20 条匹配结果。
3. **UA**：必须显式发浏览器 UA（`User-Agent: Mozilla/5.0 ... Chrome/122.0.0.0 Safari/537.36`）。空 UA 被 `ffzyapi.com` 403；`Python-urllib` 被 6/9 源及 pz.v88 包装 403；`okhttp/4.12.0`、`curl/8.x`、移动 Chrome UA 在本次 9 源全部通过。`Accept` 不必须（带/不带结果相同）；API 不要求 `Referer`，任意 Referer（甚至别的域名）不引起拒绝。
4. **响应**：9 个可达源全部是标准 MacCMS JSON，`Content-Type` 却统一是 `text/html;charset=utf-8`——**不要看 Content-Type，直接按 JSON 解析 body**。顶层固定 `code`(int=1)、`msg`(str="数据列表")、`page`(int，带 `pg` 时为 str)、`pagecount`(int)、`limit`(str="20")、`total`(int)、`list`(array)。空结果是 `code=1, list=[], total=0, pagecount=0`，不是错误。条目固定 83 个字段且每个条目都齐全；`vod_id` 为 int（解析按字符串宽容处理），其余常用字段均为 str。
5. **封面**：913 张封面全部是绝对 `https://` 地址，无协议相对 `//`、无相对路径、无占位图/空值（`vod_pic_thumb` 仅 8/913 非空，`vod_pic_slide` 全空）。唯一规整点：`lovedan.net` 有 `https://ddmf.net//upload/...` 的双斜杠路径（原样可用）。**豆瓣图床（img1/2/3/9.doubanio.com，12/913≈1.3% 封面）无 Referer 返回 418，带任意 Referer 返回 200**；其余可达图床对 UA/Referer 不敏感。Coil 需给图片请求加 Referer（如 `https://movie.douban.com/` 或该源 detail 站点）。
6. **详情**：`ac=videolist&ids=<id>` 与 `ac=detail&ids=<id>` 在 9 源上 34 次请求**全部完全一致**（HTTP 200、`list` 长度 1、83 字段、`vod_name/vod_pic/vod_content/vod_play_from/vod_play_url` 与搜索结果逐字段相同）。建议主用 `ac=videolist&ids=`，失败回退 `ac=detail&ids=`。**关键坑**：`ac=detail` 不带 `ids`（或 ids 为空）会返回最新 20 条列表（`total` 上万），所有 9 源都如此 → 解析必须校验 `list[0].vod_id == 请求 id`；不存在/非法 id（`ids=abc`、`ids=999999999999`）返回 200 + `list=[] total=0`。
7. **0 集**：2260 条扫描样本里 **0 条缺 `vod_play_url`/空串**；按当前 FreeTV `parsePlayLines`（要求 `集名$地址`）只有 **1 条（0.04%）** 解析出 0 集：`api.ukuapi88.com` 的 `vod_id=74184`「爱情盲选：荷兰篇」，其 `vod_play_url` 是 `$$$` 分两行、行内 `#` 分隔的**裸 URL（没有 `集名$` 前缀）**。给裸 URL 兜底（自动命名「第1集…」）后 0 集率变为 **0/2260**。所以 0 集过滤应基于"规整解析后的有效集数 == 0"，不能仅因没有 `$` 就藏掉。
8. **非 m3u8/mp4 地址很常见**：`jinyingzy.com` 的 `vod_play_url` **100% 是 `/play/<id>` HTML 播放页**（20/20 条，无任何 m3u8 行）；`ffzyapi.com` 首行 `feifan` 是 `/share/<id>` HTML（第二行 `ffm3u8` 才是 m3u8）；`ukuapi88` 首行 `/share/`、`guangsuapi`/`haohuazy` 首行 `/play/`，第二行分别是 m3u8。`/play/<id>` 页面内嵌 `<同路径>/index.m3u8`，实测追加 `/index.m3u8` 返回 200 `application/vnd.apple.mpegurl`（kuktxu/gsuus/hhuus 均验证）；ffzy `/share/<id>` 追加 `/index.m3u8` 为 404（m3u8 带签名，须从页面提取）。**不要按扩展名判 0 集**，否则 `jinyingzy.com` 整源会被误杀。
9. **异构源**：`zuida.xyz` JSON 合法但**完全忽略 `wd`**，任何关键词都返回最新 20 条（关键词命中 0/20，`total` 恒为全站 127249），属源侧搜索不可用；`wolongzyw.com` 返回 200 反爬 HTML；`p2100.net` 返回 200、body 仅 6 字节 `closed`；`wujinzy.me` 返回 403 Cloudflare「Just a moment...」。其余 14 源在本机网络层失败（超时 / 连接重置 / TLS EOF / 代理 502 / DNS），属环境或网络路径问题，不是协议问题。
10. **FreeTV 现状缺口**：`SearchRepository.searchUrl` 的 `&` 拼接会打挂包装型 api（bdzy1/lovedan）；`OkHttpSourceApi` 未设 UA（OkHttp 默认 `okhttp/4.x` 本次 9 源均通过，但显式浏览器 UA 更稳）；`DetailRepository.detailUrl` 用 `ac=detail` 且不校验返回 `vod_id`（ids 为空时会把最新列表首条当详情）；`parsePlayLines` 不支持裸 URL 分集；封面 `AsyncImage` 无 Referer 会丢豆瓣封面。

## 1. 28 个源可达性总表

测试请求：`<api>` 合并 `ac=videolist&wd=凡人`（包装型按第 2 节正确合并），Chrome UA + `Accept: application/json`，超时 12s。

| # | key | 名称 | api | 结果 | 说明 |
|---|-----|------|-----|------|------|
| 1 | 360zy.com | 360 资源 | `https://360zyzz.com/api.php/provide/vod` | ✅ OK | 20 条，20/20 匹配；封面 1/20 来自豆瓣图床 |
| 2 | ffzyapi.com | 非凡资源 | `https://api.ffzyapi.com/api.php/provide/vod` | ✅ OK | 20 条，20/20；空 UA 时 403 |
| 3 | zuida.xyz | 最大资源 | `https://api.zuidapi.com/api.php/provide/vod` | ⚠️ JSON 正常但搜索失效 | 忽略 `wd`/`ac`，恒返回最新 20 条，0/20 匹配 |
| 4 | jinyingzy.com | 金鹰点播 | `https://jyzyapi.com/provide/vod/from/jinyingyun/at/json` | ✅ OK | 非标准路径但同协议；20 条 20/20；播放地址仅 `/play/<id>` |
| 5 | api.ukuapi88.com | U酷影视 | `https://api.ukuapi88.com/api.php/provide/vod` | ✅ OK | 20 条 20/20；发现唯一 1 条裸 URL 分集 |
| 6 | api.guangsuapi.com | 光速资源 | `https://api.guangsuapi.com/api.php/provide/vod` | ✅ OK | 20 条 20/20 |
| 7 | www.haohuazy.com | 豪华资源 | `https://hhzyapi.com/api.php/provide/vod` | ✅ OK | 20 条 20/20（响应最慢约 4.8s） |
| 8 | bdzy1.com | 百度云zy | `https://pz.v88.qzz.io/?url=https://api.apibdzy.com/api.php/provide/vod` | ✅ OK（仅正确拼接） | `&` 拼接→404；内层合并编码→11 条 11/11；直连 `api.apibdzy.com` 本机也可通 |
| 9 | lovedan.net | 艾旦影视 | `https://pz.v88.qzz.io/?url=https://lovedan.net/api.php/provide/vod` | ✅ OK（仅正确拼接） | `&` 拼接→404；正确拼接→20 条 20/20；直连 `lovedan.net` 本机连接被重置 |
| 10 | wolongzyw.com | 卧龙资源 | `https://wolongzyw.com/api.php/provide/vod` | ❌ 非 JSON | HTTP 200 `text/html; charset=utf-8`，反爬挑战 HTML（带随机注释 `<!-- xxxxx -->`） |
| 11 | p2100.net | 飘零资源 | `https://p2100.net/api.php/provide/vod` | ❌ 非 JSON | HTTP 200 `text/html`，body 只有 6 字节 `closed`（源已关闭接口） |
| 12 | wujinzy.me | 无尽资源 | `https://api.wujinapi.me/api.php/provide/vod` | ❌ HTTP 403 | Cloudflare「Just a moment...」HTML |
| 13 | iqiyizyapi.com | 爱奇艺 | `https://iqiyizyapi.com/api.php/provide/vod` | ❌ 环境/网络 | 直连 15s 超时；代理隧道 502 |
| 14 | dbzy.tv | 豆瓣资源 | `https://caiji.dbzy5.com/api.php/provide/vod` | ❌ 环境/网络 | `getaddrinfo` DNS 解析失败（直连与代理均 502/DNS） |
| 15 | mtzy.me | 茅台资源 | `https://caiji.maotaizy.cc/api.php/provide/vod` | ❌ 环境/网络 | 直连 ConnectionReset；代理 SSL EOF |
| 16 | ikunzy.com | iKun 资源 | `https://ikunzyapi.com/api.php/provide/vod` | ❌ 环境/网络 | 直连 ConnectionReset；代理 SSL EOF |
| 17 | dyttzyapi.com | 电影天堂 | `http://caiji.dyttzyapi.com/api.php/provide/vod` | ❌ 环境/网络 | 超时/ConnectionReset；代理 502 |
| 18 | www.maoyanzy.com | 猫眼资源 | `https://api.maoyanapi.top/api.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |
| 19 | cj.lzcaiji.com | 量子资源 | `https://cj.lzcaiji.com/api.php/provide/vod` | ❌ 环境/网络 | ConnectionReset / SSL EOF |
| 20 | jszyapi.com | 极速资源 | `https://jszyapi.com/api.php/provide/vod` | ❌ 环境/网络 | ConnectionReset / 代理 502 |
| 21 | www.moduzy.net | 魔都资源 | `https://www.mdzyapi.com/api.php/provide/vod` | ❌ 环境/网络 | ConnectionReset / SSL EOF |
| 22 | bfzy.tv | 暴风资源 | `https://bfzyapi.com/api.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |
| 23 | xinlangapi.com | 新浪资源 | `https://api.xinlangapi.com/xinlangapi.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |
| 24 | api.wwzy.tv | 旺旺资源 | `https://api.wwzy.tv/api.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |
| 25 | www.subozy.com | 速播资源 | `https://subocaiji.com/api.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |
| 26 | www.hongniuzy.com | 红牛资源 | `https://www.hongniuzy2.com/api.php/provide/vod` | ❌ 环境/网络 | ConnectionReset / SSL EOF |
| 27 | caiji.moduapi.cc | 魔都动漫 | `https://caiji.moduapi.cc/api.php/provide/vod` | ❌ 环境/网络 | ConnectionReset / SSL EOF |
| 28 | www.ryzyw.com | 如意资源 | `https://cj.rycjapi.com/api.php/provide/vod` | ❌ 环境/网络 | 15s 超时；代理 502 |

统计：**9/28 返回可解析的搜索 JSON（其中 zuida 搜索语义失效）**，2/28 源侧非 JSON/关闭，1/28 源侧 403 反爬，16/28 在本机网络层失败（含直连与系统代理两种路径复核，失败形态一致或互补）。

### 1.1 环境问题 vs 源自身故障的区分

| 现象 | 归类 | 判据 / 处理 |
|------|------|-------------|
| `TimeoutError` / `ConnectionResetError (WinError 10054)` / `SSLEOFError` / `Tunnel connection failed: 502` / `getaddrinfo failed` | 本机网络路径或目标网络不可达 | 请求根本没拿到 HTTP 响应（或代理层 502）；同源直连与系统代理都失败；只能标记该源 failed，**不要据此改协议** |
| HTTP 403 + `Just a moment...` / 反爬 HTML | 源侧风控 | 已收到 HTTP 响应；UA、`?wd=` 变体、代理都试过仍 403（wujinzy） |
| HTTP 200 + `<html>`/`<!DOCTYPE` 或 body=`closed` | 源侧故障/反爬 | HTTP 成功但非 JSON（wolongzyw、p2100）→ 解析失败标记该源 failed |
| HTTP 404 `System Error`（只有包装源 `&` 拼接时） | 客户端 URL 拼接 bug | 用内层合并或 `?` 追加即恢复 200（bdzy1/lovedan） |
| HTTP 200 + 合法 JSON 但 `list=[]` | 正常空结果 | `code=1,total=0`，不是失败 |
| HTTP 200 + 合法 JSON 但关键词 0 命中（zuida） | 源侧搜索被禁用 | 仅 zuida 出现；见第 6 节 |

**判定顺序**：无 HTTP 响应（异常）→ 网络/环境，重试一次后按失败处理；有响应但非 JSON/非 2xx → 源故障；有 JSON 但 `list` 非数组或 `code != 1` → 源协议异常（失败）。

## 2. 搜索 URL 构造

### 2.1 实测矩阵（9 个可达源，Chrome UA）

| 变体（关键词「凡人」编码后） | 结果 |
|------|------|
| `?ac=videolist&wd=<enc>`（基线） | 9/9 正常；每源 20 条（bdzy 11 条） |
| `?ac=videolist&wd=<enc>&pg=1` | `list`/`total`/顺序与基线一致；仅多个源 `page` 由 int `1` 变 str `"1"` |
| `?ac=videolist&wd=<enc>&pg=2` | 正常翻页（360zy/jinying/ukuapi/guangsu/haohuazy/lovedan/zuida 第 2 页不同）；ffzy、bdzy 第 2 页 `list=[]` |
| `?wd=<enc>`（无 `ac`） | 与基线完全相同（9/9） |
| `?ac=list&wd=<enc>` | 与基线完全相同（9/9） |
| `pg=1` 放在 `wd` 前 | 与基线相同 |
| `api` 末尾加 `/` 再拼 `?ac=...` | 9/9 正常，与不加 `/` 相同（含 jinyingzy 的 `/at/json` 路径加 `/`） |
| 包装型 `pz.v88.qzz.io/?url=<api>&ac=videolist&wd=<enc>`（FreeTV 现写法） | **404** `System Error` HTML（bdzy、lovedan 均复现 2 次） |
| 包装型 `pz.v88.qzz.io/?url=<api>?ac=videolist&wd=<enc>`（`?` 追加） | 200，bdzy 11 条、lovedan 20 条，全部匹配 |
| 包装型 `https://pz.v88.qzz.io/?url=<percentEncode(内层api?ac=videolist&wd=凡人)>` | 200，bdzy 11/11、lovedan 20/20（推荐） |

### 2.2 关键词编码

- `URLEncoder.encode(keyword, "UTF-8")` 可用：空格编码成 `+` 与 `%20` 在所有源结果一致（jinying/guangsu/haohuazy 对「凡人 修仙」返回 20 条，`+` 与 `%20` 都=319 total；其他源返回 0 条）。
- 特殊字符 `& # + %` 经编码（`%26 %23 %2B %25`）后无报错：360zy/ffzy/ukuapi/bdzy/lovedan 返回空 `list=[]`、code=1；jinying/guangsu/haohuazy/zuida 忽略异常关键词返回默认列表（源侧行为，非 URL 截断）。
- 结论：保持现 `URLEncoder` 即可，必须编码。

### 2.3 推荐的 URL 拼接规则（可直接实现）

```
fun buildCmsUrl(api: String, params: String /* "ac=videolist&wd=..."，已编码 */): String {
    // 1) 代理包装：api 的查询串里只有 url=https://...（如 pz.v88.qzz.io）
    val base = api.substringBefore('?')
    val query = api.substringAfter('?', "")
    if (query.startsWith("url=") && !query.contains('&')) {
        val inner = query.removePrefix("url=").let { URLDecoder.decode(it, "UTF-8") }
        val sep = if (inner.contains('?')) '&' else '?'
        val merged = inner + sep + params
        val enc = URLEncoder.encode(merged, "UTF-8") // 注意：URLEncoder 会把空格变 +，目标 URL 无空格可接受；或用 PercentEncoding
        return "$base?url=$enc"
    }
    // 2) 普通 api：无 ? 用 ?，已有查询串用 &
    val sep = if (api.contains('?')) '&' else '?'
    return "$api$sep$params"
}
```

搜索参数固定 `ac=videolist&wd=<enc>`（不强制 `pg`，需要翻页再带 `pg=N`）。若保留现在的 `&` 分支，至少要对 `?url=` 包装特判（否则 bdzy1/lovedan 永远 404）。实测 `pz.v88.qzz.io` 也接受对包装直接 `?ac=videolist&wd=` 的追加写法（`&` 不行），但内层合并编码语义最清晰。

### 2.4 请求头

| 头 | 实测 |
|----|------|
| `User-Agent` 无（空/缺省） | ffzyapi 403；其余 8 源通过 |
| `User-Agent: Python-urllib/3.13` | 6/9 源 403（jinying/ukuapi/zuida/bdzy/lovedan/ffzy）+ 360zy/guangsu/haohuazy 通过 |
| `User-Agent: okhttp/4.12.0` | 9/9 200 |
| `User-Agent: curl/8.23.0` | 9/9 200 |
| Chrome 122 UA（Win / Android） | 9/9 200 |
| `Accept: application/json` 有/无 / `Accept: text/html` | 无差异，9/9 200 |
| `Referer: https://example.com/` 或源 detail/api 地址 | 无差异，9/9 200；API 不需要 Referer |

**推荐**：`OkHttpSourceApi` 给所有请求加浏览器 Chrome UA（如 `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36`）与 `Accept: application/json`。注意：`okhttp/4.x` 默认 UA 本次也全过，但某些源明确拦截空 UA/Python UA，显式 UA 是零成本保险。

## 3. 响应结构与字段

### 3.1 顶层结构（9/9 源一致）

```json
{"code":1,"msg":"数据列表","page":1,"pagecount":3,"limit":"20","total":51,"list":[ ... ]}
```

| 字段 | 类型 | 说明 |
|------|------|------|
| `code` | int | 成功恒为 `1`（空结果也是 1）；采样中未见 0/其他 |
| `msg` | str | 恒为 `"数据列表"`（UTF-8） |
| `page` | int（带 `pg` 时为 str `"1"`） | 360zy/ffzy/jinying/ukuapi/guangsu/haohuazy 均观察到 int↔str 切换，解析要兼容 |
| `pagecount` | int | 空结果=0；zuida=6363（全站） |
| `limit` | str | `"20"` |
| `total` | int | 命中总数；空结果=0 |
| `list` | array | 空结果为 `[]`；长度可小于 20（bdzy 11、ukuapi 第 2 页 11、ffzy「修仙」19） |

空结果真实样本（9/9 源对 `wd=zzzz不存在zzzz`）：`{"code":1,"msg":"数据列表","page":"1","pagecount":0,"limit":"20","total":0,"list":[]}`。

### 3.2 条目字段（9 源 × 20 条样本）

每个条目**固定 83 个 key，全部出现**（`keys` 与 MacCMS 标准字段完全一致：`vod_id, type_id, type_id_1, group_id, vod_name, vod_sub, vod_en, vod_status, vod_letter, vod_color, vod_tag, vod_class, vod_pic, vod_pic_thumb, vod_pic_slide, vod_pic_screenshot, vod_actor, vod_director, vod_writer, vod_behind, vod_blurb, vod_remarks, vod_pubdate, vod_total, vod_serial, vod_tv, vod_weekday, vod_area, vod_lang, vod_year, vod_version, vod_state, vod_author, vod_jumpurl, vod_tpl, vod_tpl_play, vod_tpl_down, vod_isend, vod_lock, vod_level, vod_copyright, vod_points, vod_points_play, vod_points_down, vod_hits, vod_hits_day, vod_hits_week, vod_hits_month, vod_duration, vod_up, vod_down, vod_score, vod_score_all, vod_score_num, vod_time, vod_time_add, vod_time_hits, vod_time_make, vod_trysee, vod_douban_id, vod_douban_score, vod_reurl, vod_rel_vod, vod_rel_art, vod_pwd, vod_pwd_url, vod_pwd_play, vod_pwd_play_url, vod_pwd_down, vod_pwd_down_url, vod_content, vod_play_from, vod_play_server, vod_play_note, vod_play_url, vod_down_from, vod_down_server, vod_down_note, vod_down_url, vod_plot, vod_plot_name, vod_plot_detail, type_name`）。

搜索展示所需字段（9 源 171 条首屏样本统计）：

| 字段 | 类型 | 空值/缺失 | 备注 |
|------|------|-----------|------|
| `vod_id` | int（全部样本） | 0 | 转字符串存储；解析用 JsonPrimitive.content 兼容 int/str |
| `vod_name` | str | 0 缺失、0 空白 | 全部条目可作标题 |
| `vod_pic` | str（绝对 https） | 0 空/缺 | 见第 4 节 |
| `vod_pic_thumb` | str | 仅 8/913 非空 | 不可依赖 |
| `vod_pic_slide` | str | 913/913 空 | 不可依赖 |
| `vod_year` | str | 0 | 如 `"2026"`、`"2020"` |
| `vod_remarks` | str | 0 | 如 `"更新至204集"`、`"全集完结"`、`"更新第12集"` |
| `vod_play_from` | str | 0 | `$$$` 分隔线路名，1–8 条（lovedan 最多 8 条） |
| `vod_play_url` | str | 0 空/缺 | 与 `vod_play_from` 的 `$$$` 段数**完全对齐**（171 条 + 2260 条扫描 0 不匹配） |
| `type_name` | str | 0 | 如 `"国产动漫"`、`"AI漫剧"`、`"日韩动漫"` |
| `vod_content` | str | 搜索常为空：360zy 20/20 空、ukuapi 19/20 空、ffzy 8/20 空、lovedan 1/20 空 | **详情里也可能仍为空**（360zy 详情 content=0 字符、ukuapi 某条=0）；不能作为失败条件 |
| `vod_sub` / `vod_blurb` / `vod_total` / `vod_score` / `vod_area` / `vod_lang` / `vod_class` | 多为 str（`vod_total` 为 int） | 经常为空或 0 | 非核心字段，宽容解析 |

典型搜索条目片段：

```json
// ffzyapi.com（两线路：feifan 为 /share/ HTML，ffm3u8 为 m3u8）
{"vod_id":28356,"vod_name":"凡人修仙传","vod_pic":"https://web.feifeiacc.vip/upload/vod/20230104-1/c4b8d64c41594a01bee87f7abc1ee58e.jpg","vod_year":"2020","vod_remarks":"更新至第204集","vod_play_from":"feifan$$$ffm3u8","vod_play_url":"第01集$https://vip.ffzy-play9.com/share/523d6984fa5aa355c0f4b63b564ce892#第02集$https://vip.ffzy-play9.com/share/502580f36671b14a02c2fb5499046766#...","type_name":"国产动漫"}

// jinyingzy.com（仅一条 /play/ 线路）
{"vod_id":166779,"vod_name":"凡人修仙之一罐灵草到道祖第三十九季","vod_pic":"https://image.jinyingimg.com/cover/eef72541832904be165c4065326b89a3.jpg","vod_year":"2026","vod_remarks":"全集完结","vod_play_from":"jinyingyun","vod_play_url":"全集完结$https://hd.kuktxu.com/play/bW6jL74a#...","type_name":"AI漫剧"}

// lovedan.net（8 条线路，封面带双斜杠路径）
{"vod_id":11767,"vod_name":"凡人修仙传","vod_pic":"https://ddmf.net//upload/vod/20211002-12/5aca8f0c12e884744552b82ed9e56419.jpg","vod_year":"2020","vod_remarks":"更新第204集","vod_play_from":"wjm3u8$$$sdm3u8$$$jinyingm3u8$$$kcm3u8$$$ffm3u8$$$lzm3u8$$$okm3u8$$$1080zyk","vod_play_url":"第01集$https://v6.ppqrrs.com/wjv6/202309/08/3FGdqHzdFp1/video/index.m3u8#...","type_name":"国产动漫"}

// zuida.xyz（合法结构，但 vod_name 与搜索词无关：wd 被忽略）
{"vod_id":130946,"vod_name":"FX战士久留美","vod_pic":"https://ok.zuidapic.com/upload/vod/20261217-1/10684397cbafbb9fe412c76d9b8a05b3.jpg","vod_year":"2026","vod_remarks":"更新第12集","vod_play_from":"zuidam3u8","vod_play_url":"第01集$https://v15.zuidazym3u8.com/yyv15/202609/27/cHmbDXcE5i27/video/index.m3u8#...","type_name":"日韩动漫"}
```

其他源代表值：`360zy.com` `vod_id=99215`「凡人修仙传 慕兰之战」`vod_pic=https://img9.doubanio.com/view/photo/s_ratio_poster/public/p2924351735.webp`、单线路 `360zy`（m3u8）；`api.ukuapi88.com` `vod_id=348`「凡人修仙传」`vod_pic=https://img.ukuapi88.com/upload/vod/20250503-1/2da186a36a91e59ffb51a0d84970442b.webp`、`ukyun$$$ukm3u8`；`api.guangsuapi.com` `vod_id=226849`、`gsyun$$$gsm3u8`；`www.haohuazy.com` `vod_id=186757`、`hhyun$$$hhm3u8`、`vod_pic=https://hhmage.com/cover/...jpg`；`bdzy1.com` `vod_id=1318`「凡人修仙传」、单线路 `dbm3u8`（全 m3u8）、`vod_pic=https://img.bdzyimg1.com/upload/vod/...jpg`。

## 4. 封面（`vod_pic`）

- 扫描 913 张封面（3 关键词 × 2 页 × 可达源）：**913/913 是 `https://` 绝对地址**，没有 `http://`、`//` 协议相对、站内相对路径、`?` 参数、空格/引号或占位图文件名；无重复占位图。
- 唯一异常形态：`https://ddmf.net//upload/...`（lovedan，路径双斜杠）——原样 URL 可被服务端接受，无需改写；只做 `trim()` 即可。
- 图床分布（913 张）：`ok.zuidapic.com` 120、`img.guangsuimage.com` 120、`ddmf.net` 117、`img.ukuapi88.com` 103、`image.jinyingimg.com` 100、`hhmage.com` 100、`www.imgzy360.com:7788` 88、`web.feifeiacc.vip` 79、`img.bdzyimg1.com` 71、`img9.doubanio.com` 5、`img3.doubanio.com` 5、`img1.doubanio.com` 1、`img2.doubanio.com` 1、`hongniuzyimage.com` 1、`p.lzp261118.com` 1、`pic.okzyw.xyz` 1。

图片实际加载测试（GET，读前 512–2048 字节）：

| 图床（样本） | 无 UA / Chrome / okhttp | 任意 Referer | 结论 |
|---|---|---|---|
| `img9/img1/img2/img3.doubanio.com` | **418** `text/html`（`none`/`chrome`/`okhttp` 全 418） | **200 `image/webp`**（`https://movie.douban.com/`、`https://360zy.com/`、api 地址 都 200） | 豆瓣防盗链需要 Referer；360zy 约 5% 封面（全样本 1.3%）受影响 |
| `www.imgzy360.com:7788` | 200 `image/jpeg` | 200 | 不敏感 |
| `img.guangsuimage.com` / `image.jinyingimg.com` / `hhmage.com` / `hongniuzyimage.com` | 200 `image/jpeg` | 200 | 不敏感 |
| `img.ukuapi88.com` | 200 `image/webp` | 200 | 不敏感 |
| `img.bdzyimg1.com` | 200 `image/jpeg` | 200 | 不敏感 |
| `web.feifeiacc.vip`（ffzy） | 连接重置（Python 与 curl、直连与系统代理结果相同，0 字节） | 同左 | 本机网络/目标图床不可达，不是 Referer/UA 问题 |
| `ok.zuidapic.com`（zuida） | 连接重置（同上） | 同上 | 同上 |
| `ddmf.net`（lovedan） | 连接重置（同上） | 同上 | 同上 |
| `p.lzp261118.com`（lovedan） | 超时 | 超时 | 同上 |

**规整规则**：
1. `vod_pic` 非空白就原样使用（可 `trim()`）；兼容兜底：`//host/...` → `https://host/...`，以 `/` 开头 → 拼 API 的 scheme+host（样本中未出现，仅防御）。
2. **Coil 需要 Referer**：给图片请求统一加 `Referer`（实测 `https://movie.douban.com/` 与各源站点地址都让豆瓣 200，且不破坏其他可达图床），并加浏览器 UA。Coil 默认不带 Referer（OkHttp 默认 okhttp UA）→ 豆瓣封面 418。实现可在 `ImageLoader.Builder` 的 `addHeader("Referer", ...)`/`OkHttpClient` 拦截器，或对 `*.doubanio.com` 单独加；加载失败用占位图兜底。

## 5. 详情接口

### 5.1 `ac=videolist&ids=` vs `ac=detail&ids=`

对 9 源各取 1–2 个搜索所得 `vod_id`（共 17 个 id × 2 模式 = 34 请求）：

- 全部 HTTP 200、`code=1`、`total=1`、`list.size=1`、条目 83 字段；
- 两种 `ac` 返回**完全相同**：`vod_name`、`vod_pic`、`vod_content`、`vod_year`、`vod_remarks`、`type_name`、`vod_play_from`、`vod_play_url` 与搜索条目逐字段相等（`vod_play_url` 字符串完全一致，集数一致；`vod_content` 搜索为空则详情也为空，如 360zy 0 字符、ukuapi 某条 0 字符）；
- 详情没有比搜索多出任何字段（仍是 83 个 key）。

结论：9 个可达源不存在 `ac=detail` 与 `ac=videolist` 的可用性差异。**推荐主用 `ac=videolist&ids=<enc>`**（与搜索同一参数口径，且 MyTV 仓库注明不要用 `ac=detail`，对配置外源更稳），**失败再回退 `ac=detail&ids=<enc>`**。

### 5.2 边界行为（9/9 源一致）

| 请求 | 响应 |
|------|------|
| `ac=detail&ids=999999999999` 或 `ac=videolist&ids=999999999999` | 200，`code=1,total=0,list=[]`，`pagecount=0` |
| `ac=detail&ids=abc` | 200，`list=[]`，`total=0` |
| `ac=detail`（不带 `ids`） | **200，返回最新 20 条列表**，`total` 为该站全站数（如 360zy total=77210、zuida=127249、lovedan=193319）——**绝不能把首条当详情** |
| `ac=detail&ids=<id1>,<id2>` | 200，`list` 2 条，按请求顺序 |
| `ac=videolist&ac=detail&ids=<id>` | 200，1 条（等同 detail） |
| `ac=detail&ids=<id>&pg=1` | 200，1 条 |

### 5.3 详情回退规则（可直接实现）

```
suspend fun fetchDetail(source, movieId):
    // 1) 主请求 ac=videolist&ids=<enc>
    // 2) 校验：HTTP 2xx && JSON 解析成功 && code==1 && list is array && list.size>=1
    //          && list[0].vod_id 转为字符串 == movieId && vod_name 非空白
    // 3) 任一不满足（网络/超时/解析/空/ID 不匹配）→ 回退一次 ac=detail&ids=<enc>，同样校验
    // 4) 回退仍失败 → 抛 DetailFetchException（网络错误 / 无可展示内容）
    // 注意：响应 list=[] 且 total=0 表示"该 id 不存在/已下架"，可直接报错，无需重试超过一次
```

校验 `vod_id == movieId` 是关键：防止服务端忽略 `ids`（无 ids 或未来源行为变化）时把最新列表的第一条当成用户点开的影片。

## 6. 异构源与异常响应

| 源 | 形态 | 解析/处理建议 |
|----|------|---------------|
| `zuida.xyz` | JSON 合法、83 字段齐全、`vod_play_url` 正常，但 `wd`/`ac`/`pg` 对搜索结果无影响：任意关键词（含 `zzzz不存在zzzz`）都返回最新 20 条（`total`≈127249，`pagecount`=6363），关键词命中 0/20；**但 `ids=<id>` 详情正常** | 搜索阶段可选：按 `vod_name` 是否包含关键词判定，若整页 0 命中且关键词非空 → 视为搜索不可用/无结果（9 源中仅 zuida 出现；其余 8 源命中率均 20/20 或 11/11）。或将 zuida 标为"搜索不可用"；不要因为它 JSON 正常就展示无关结果 |
| `jinyingzy.com` | API 路径非标准 `/provide/vod/from/jinyingyun/at/json`（没有 `api.php`），但查询参数与响应与标准 MacCMS 相同 | 保持原 api 字符串，按普通 api 拼 `?ac=videolist&wd=` 即可 |
| `bdzy1.com` / `lovedan.net` | api 是 `pz.v88.qzz.io/?url=<内层api>` 代理包装；按 `&` 追加 404，`?` 追加或内层编码 200；本机直连 lovedan 连接重置、直连 api.apibdzy.com 可通 | 按第 2.3 节特判 `url=` 包装 |
| `wolongzyw.com` | HTTP 200 `text/html`，`<!-- 随机数 --><!DOCTYPE html>` 反爬挑战页 | 非 JSON → 该源 failed（不得当空结果） |
| `p2100.net` | HTTP 200 `text/html`，body=`closed`（6 字节） | 非 JSON → 该源 failed |
| `wujinzy.me` | HTTP 403 Cloudflare「Just a moment...」HTML | 非 2xx → 该源 failed |
| 所有可达 JSON 源 | `Content-Type: text/html;charset=utf-8`（即使 body 是 JSON） | **不要校验 Content-Type**；直接 `Json.parseToJsonElement(body.trim())`，容忍 UTF-8 BOM；根不是对象/`list` 非数组按"空结果"或失败（现行 SearchRepository 策略可保留：根非对象/list 缺失→空结果；JSON 解析异常→failed） |
| 全部可达源 | 未发现 `list` 元素非对象、`vod_name` 缺失、`vod_id` 为字符串、字段类型错位 | 现有宽容解析足够；`vod_id` 用 `.content` 读，天然兼容 int/str |

## 7. "0 集"定义、命中率与过滤

### 7.1 实测数据

扫描范围：关键词「凡人 / 修仙 / 爱情 / 2026」× 每源第 1–4 页（部分页失败/无页），共 **2260 条**有效搜索条目（360zy 291、ffzy 137、zuida 320、jinying 301、ukuapi 142、guangsu 301、haohuazy 301、bdzy 171、lovedan 296）。

| 类别 | 条数 | 比例 |
|------|------|------|
| `vod_play_url` 缺失/空串 | 0 / 2260 | 0% |
| 有 `vod_play_url` 但按 `集名$地址`（FreeTV 现行 `parsePlayLines`）解析出 0 集 | 1 / 2260 | 0.04%（仅 `ukuapi88` `vod_id=74184`「爱情盲选：荷兰篇」，关键词「爱情」） |
| 给裸 URL 兜底后仍 0 集（无任何 http 地址） | 0 / 2260 | 0% |

首屏「凡人」：9 源全部 20/20（bdzy 11/11）有 `vod_play_url`，每条第 1 条线路至少 1 集，最多 1460 集（lovedan），`vod_play_from` 线路数= `vod_play_url` 的 `$$$` 段数，无一错位。

唯一 0 集样本（ukuapi88，`vod_id=74184`）：

```json
{"vod_name":"爱情盲选：荷兰篇","vod_remarks":"更新至09集","vod_play_from":"ukyun$$$ukm3u8",
 "vod_play_url":"https://ukzy.ukubf8.com/share/CXpz1NiWRv#https://ukzy.ukubf8.com/share/BcNcsmmkmR#...$$$https://ukzy.ukubf8.com/20261014/ht6YnHa9/index.m3u8#https://ukzy.ukubf8.com/20261014/i3OARuN2/index.m3u8#..."}
```

两行分别 9 个 `/share/` 与 9 个 `m3u8` **裸 URL**（没有 `集名$`），现行解析器会整条跳过 → 误判 0 集；第二行 9 个 m3u8 实测可访问（`https://ukzy.ukubf8.com/20261014/ht6YnHa9/index.m3u8` → 200 `application/vnd.apple.mpegurl`）。裸 URL 兜底（自动命名 `第1集…`）后全样本 0 条真 0 集。

### 7.2 0 集定义与过滤规则

- **定义**：对条目 `vod_play_url` 做规整解析（含裸 URL 兜底）后，有效集数（或有效线路）为 0 → 记为「0 集」。即 `vod_play_url` 缺失/空/全空白，或所有段都没有可解析出「非空地址」的集。
- **不要**仅因缺少 `$` 就判 0 集（0.04% 误杀，真实存在于 ukuapi88）。
- **不要**按 `.m3u8/.mp4` 扩展名过滤线路/判 0 集（见 7.3，会误杀整源）。
- **过滤**：搜索聚合时可按规整解析后的集数==0 隐藏条目；若想零误杀，可在 `vod_play_url` 为空/无法解析且 `vod_id` 非空时先请求一次详情（`ac=videolist&ids=`）确认，不过样本中搜索与详情 play_url 完全一致，收益极低。
- 若 UI 需要「集数徽标」：用规整解析的集数（按主线路或全部线路总集数）即可。

### 7.3 `vod_play_url` 中的非 m3u8/mp4 地址（「凡人」各源 20 条首屏统计）

| 源 | 线路名 → 地址形态（集数） | 说明 |
|----|--------------------------|------|
| 360zy.com | `360zy` → m3u8（91） | 全 m3u8 |
| ffzyapi.com | `feifan` → `/share/<id>` HTML（827）；`ffm3u8` → m3u8（827） | 首行是 HTML 播放页；`/share/<id>` 追加 `/index.m3u8` 实测 404；页面 JS 内有 `const url = "/2023.../index.m3u8?sign=..."` |
| jinyingzy.com | `jinyingyun` → `/play/<id>` HTML（376） | **100% 非 m3u8**；详情/搜索均无 m3u8 行。`/play/<id>` 页面为 DPlayer，内嵌 `const vid = 'https://hd.kuktxu.com/play/<id>/index.m3u8'`；把地址改为 `<原地址>/index.m3u8` 实测返回 200 HLS |
| api.ukuapi88.com | `ukyun` → `/share/<id>` HTML（223）；`ukm3u8` → m3u8（223） | 首行 HTML；还有裸 URL 分集特例 |
| api.guangsuapi.com | `gsyun` → `/play/<id>` HTML（376）；`gsm3u8` → m3u8（376） | `/play/<id>/index.m3u8` 实测 200 HLS |
| www.haohuazy.com | `hhyun` → `/play/<id>` HTML（376）；`hhm3u8` → m3u8（376） | `/play/<id>/index.m3u8` 实测 200 HLS |
| bdzy1.com | `dbm3u8` → m3u8（263） | 全 m3u8 |
| lovedan.net | 最多 8 条线路：`wjm3u8/sdm3u8/jinyingm3u8/kcm3u8/ffm3u8/lzm3u8/okm3u8/1080zyk/hnm3u8` 全 m3u8（2077 m3u8 + 1 条 `.m3u`） | 全 m3u8；1 条 `https://v6.ppqrrs.com/wjv6/.../index.m3u`（`.m3u` 后缀，请求时环境读取失败，未确认内容；仍应保留） |
| zuida.xyz | `zuidam3u8` → m3u8（2204） | 全 m3u8（但搜索结果无关） |

结论：**`vod_play_url` 确实大量包含非 m3u8/mp4 地址**（`/play/`、`/share/` HTML 页）。「可播放」不应以媒体扩展名判断；模型层保留所有 http(s) 线路。若播放器（ExoPlayer）只吃直链 HLS：
- 线路里已有 m3u8（ffzy/ukuapi/guangsu/haohuazy 的第二行）时优先选 m3u8 行；
- 仅 `/play/<id>` 的源（jinyingzy）或需要首行时，可在播放前把 `<scheme>://<host>/play/<id>` 规整为 `<原 URL 去尾斜杠>/index.m3u8`（kuktxu、gsuus、hhuus 三家族实测 200 HLS）；
- `/share/<id>`（ffzy/ukuapi）不能简单加 `/index.m3u8`（ffzy 404），需解析页面 `url` 变量或直接弃用该行（不影响 ffzy，因其有 ffm3u8 行）。

## 8. 推荐规则清单（实现口径）

### 8.1 搜索（`SearchRepository` + `OkHttpSourceApi`）
1. URL：`buildCmsUrl(api, "ac=videolist&wd=" + URLEncoder.encode(keyword, "UTF-8"))`，其中 `?url=<target>` 包装要内层合并再整体编码；普通 api 没 `?` 用 `?`、已有查询用 `&`；末尾 `/` 无需处理。
2. 请求头：显式 `User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36`，`Accept: application/json`；不需要 Referer。
3. 响应：HTTP 2xx 后忽略 Content-Type，`trim()` 后按 JSON 解析。解析失败/非对象/HTTP 非 2xx/超时 → 该源 `failed`（单源隔离，沿用现行策略）；`list` 缺失/非数组 → 空结果；`list=[]`、`total=0` 是正常空结果。
4. 条目：只取对象；`vod_name` trim 后非空才保留；`vod_pic` trim 后非空作 posterUrl；`vod_id` 用 `.content` 转字符串（int/str 均兼容）；其余字段按需宽容读取（`vod_play_url`/`vod_play_from` 可顺手解析集数）。
5. 关键词相关性（针对 zuida 类源）：搜索返回非空 `list` 但整页 `vod_name` 都不包含关键词时，可视为该源搜索不可用（不展示其条目），是否实现由产品决定；至少不要惊讶于 zuida 返回无关条目。

### 8.2 详情（`DetailRepository`）
1. 主请求 `ac=videolist&ids=<URLEncoder.encode(movieId)>`；回退一次 `ac=detail&ids=<...>`（同样走 `buildCmsUrl`，包装源同样内层合并）。
2. 成功校验：`code==1`、`list` 非空、`list[0]` 为对象、`list[0].vod_id` 字符串等于请求 `movieId`、`vod_name` 非空白；任一失败（含空 `list`）→ 若没用过回退则换 `ac=detail` 再试，否则抛错。
3. 字段映射：`posterUrl = vod_pic`（trim 后非空才保留）、`synopsis = stripHtml(vod_content)`（为空则为 null）、`lines = parsePlayLines(vod_play_from, vod_play_url)`。缺 `vod_pic`/`vod_content` 不算失败；`vod_content` 为空很常见。
4. 注意 `ac=detail` 无 `ids` 会返回最新列表，绝不能省略 `ids`，也不能跳过 `vod_id` 校验。

### 8.3 播放线路与 0 集（`PlayLines.kt`）
1. 保留现有 `$$$`（及 `###` 兼容）分线路、`#` 分集、`集名$地址` 规则；**新增裸 URL 兜底**：某线路段内没有任何 `$`、但按 `#` 切开后有以 `http://`/`https://` 开头的非空段时，视为分集，集名自动生成 `第1集`、`第2集`…（或 `1`、`2`…）。
2. 只丢弃：空段、集名或地址为空、地址不是非空字符串的段；**不按扩展名、不按域名、不按 /play/ /share/ 过滤**。
3. 「0 集」= 规整解析后 `lines` 为空/无任何有效集；搜索卡片如需过滤，按此判断（本次样本兜底后 0/2260；兜底前 1/2260）。
4. 可选播放规整（不改变模型字段）：当需要 ExoPlayer 直链时，对 `/play/<id>` 形式地址优先尝试 `<地址>/index.m3u8`（kuktxu/gsuus/hhuus 实测有效），或选已有 m3u8 线路；对 `/share/<id>` 不要盲目拼 `/index.m3u8`。

### 8.4 封面加载
1. `vod_pic` 只 trim，原样作为 Coil 模型（全部绝对 https，含 `ddmf.net//upload` 原样即可）；防御性处理 `//` → `https://`、`/path` → API origin + path。
2. 给 Coil `ImageLoader` 的请求统一加 `Referer`（如 `https://movie.douban.com/`，或按源用 `source.detail + "/"`）和浏览器 UA；否则 `*.doubanio.com` 封面 418（约 1.3% 封面）。
3. 加载失败保留占位/错误图；图床连接重置（web.feifeiacc.vip、ok.zuidapic.com、ddmf.net）为本机网络/图床不可达，不是客户端头部错误。

## 9. 附：样本文件与复现脚本

测试脚本与原始响应保存在临时目录 `C:/Users/shiro/AppData/Local/Temp/wf-research-cms-protocol/`（未入库）：`wf.py`（直连 HTTP 客户端/UA/编码工具）、`data/s_<source>.json`（9 源「凡人」搜索原始响应）、`data/probe28.json`（28 源可达性分类）、`data/scan_summary.json`（4 关键词 × 4 页 0 集扫描统计）、`data/pichosts.json`（封面图床统计）。

复现单源请求示例（curl）：

```bash
curl -k --max-time 15 -A "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36" \
  "https://api.ffzyapi.com/api.php/provide/vod?ac=videolist&wd=%E5%87%A1%E4%BA%BA"
# 包装源（内层编码）：
curl -k --max-time 15 -A "Mozilla/5.0 ... Chrome/122.0.0.0 Safari/537.36" \
  "https://pz.v88.qzz.io/?url=$(python -c "import urllib.parse;print(urllib.parse.quote('https://api.apibdzy.com/api.php/provide/vod?ac=videolist&wd=凡人',safe=''))")"
```
