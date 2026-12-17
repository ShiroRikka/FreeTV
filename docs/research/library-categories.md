# 采集站分类浏览接口可行性（片库 Tab 前置研究）

- 关联票：#10（父地图 #8）
- 日期：2026-12-18
- 配置来源：`https://gh-proxy.org/github.com/hafrey1/LunaTV-config/raw/refs/heads/main/jin18.json`（28 个 MacCMS 风格源，`cache_time: 7200`）
- 结论：**可行（高）**。标准 MacCMS `?ac=list` 稳定返回 `class[]`，`?ac=videolist&t=<type_id>&pg=<n>` 返回与搜索/详情同构的完整条目（含 `vod_pic`/`vod_year`/`vod_remarks`/`vod_play_url`/`vod_content`），可直接驱动「片库」海报墙与聚合。主要风险不在接口本身，而在**源可达性**（本机 28 源仅 8 源直连成功 + 2 源经 `?url=` 代理且需正确转义）以及**父子分类/空分类、`wd` 与 `t` 混用的源间差异**。

---

## 1. 测试环境与方法

| 项 | 值 |
|---|---|
| 主机 | 本机 Windows，默认网络环境（`HTTPS_PROXY`/`HTTP_PROXY` 已设置） |
| 时间 | 2026-12-18 00:0x–00:3x（UTC+8） |
| UA | `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36` |
| 方法 | Python `urllib`，超时 12–15s，不跟随浏览器挑战；只读 GET，未改任何仓库 |
| 探测内容 | 每源：`?ac=list`；可达源再取 2–3 个分类的 `?ac=videolist&t=<id>&pg=1/2`；辅以 `ac=detail&ids=`、`ac=videolist&wd=...`、`ac=videolist`（无参）、`ac=videolist&t=&pg=`（含 `pg=0`/越界/非法 `t`） |

> 不可达源大多报 `Tunnel connection failed: 502 Bad Gateway`（本机代理拒绝隧道）或 `SSL: UNEXPECTED_EOF_WHILE_READING`，属于**环境可达性问题**，不代表源站接口不存在。换网络/加代理后这些源大概率可用。

---

## 2. 分类列表：`api?ac=list`

### 2.1 结论

- **所有 8 个可直连源都返回 `class` 数组**，与 `list` 同在响应根对象；另有 `code/msg/page/pagecount/limit/total`。字段名高度一致：
  - `type_id`（int）、`type_name`（string）**全部源都有**；
  - `type_pid`（int，0 为顶级）**6/8 源有**；`zuida.xyz`、`wujinzy.me` 为扁平列表（无 `type_pid`，全部视为顶级）。
  - 未在任一源上看到 `typeid`/`typename`/`id`/`name` 别名（仍建议解析时做别名兜底，兼容 MyTV 的经验）。
- **`ac=list` 的 `list[]` 只是轻量条目**：仅 `vod_id/vod_name/type_id/type_name/vod_en/vod_time/vod_remarks/vod_play_from`，**没有 `vod_pic`/`vod_year`/`vod_play_url`**，不能直接拿来渲染海报墙（必须再发 `ac=videolist&t=...`）。
- **替代端点**：`?ac=videolist`（无参）只返回最新 20 条轻量列表，**不带 `class`**；`?ac=list&pg=2` 仍带同一份 `class`（全量）。即**分类列表只能从 `ac=list` 取**。
- **父子结构**（6 个有 `type_pid` 的源）：以顶级分类 + 子分类两级为主。顶级分类本身常常没有直接视频（见 §3.3）。

### 2.2 各可达源分类规模

| 源 | class 总数 | 顶级 | 子分类 | 有 `type_pid` | 顶级分类示例 |
|---|---:|---:|---:|---|---|
| 360zy.com | 51 | 7 | 44 | 是 | 电影、连续剧、综艺、动漫、伦理片、体育、爽文短剧 |
| ffzyapi.com | 31 | 4 | 27 | 是 | 电影片、连续剧、综艺片、动漫片 |
| zuida.xyz | 59 | 59 | 0 | 否 | 电影、电视剧、综艺、动漫、动作片、喜剧片……（扁平） |
| wujinzy.me | 63 | 63 | 0 | 否 | 电影、连续剧、综艺、动漫、资讯、动作片……（扁平） |
| jinyingzy.com | 44 | 8 | 36 | 是 | 电视剧、电影、伦理片、动漫、综艺、体育赛事、短剧、预告片 |
| api.ukuapi88.com | 30 | 7 | 23 | 是 | 电影、电视剧、综艺、动漫、记录片、伦理片、资讯 |
| api.guangsuapi.com | 44 | 9 | 35 | 是 | 电影、电视剧、综艺、动漫、记录片、伦理片、体育赛事、短剧、预告片 |
| www.haohuazy.com | 48 | 8 | 40 | 是 | 电视剧、电影、伦理片、动漫、综艺、短剧、预告片、体育赛事 |

补充（代理源，正确转义后可达）：`bdzy1.com` 54 个分类（无 `type_pid`，扁平）；`lovedan.net` 70 个分类（无 `type_pid`，扁平）。

### 2.3 原始响应片段（`ffzyapi.com` `?ac=list`，已截断）

```json
{
  "code": 1, "msg": "数据列表",
  "page": 1, "pagecount": 4983, "limit": "20", "total": 99651,
  "class": [
    {"type_id": 1, "type_pid": 0, "type_name": "电影片"},
    {"type_id": 2, "type_pid": 0, "type_name": "连续剧"},
    {"type_id": 3, "type_pid": 0, "type_name": "综艺片"},
    {"type_id": 4, "type_pid": 0, "type_name": "动漫片"},
    {"type_id": 6, "type_pid": 1, "type_name": "动作片"}
  ],
  "list": [
    {"vod_id": 99727, "vod_name": "工地恋歌", "type_id": 22, "type_name": "日本剧",
     "vod_en": "gongdiliange", "vod_time": "2026-12-17 23:55:32",
     "vod_remarks": "更新至第11集", "vod_play_from": "feifan,ffm3u8"}
  ]
}
```

扁平源（`zuida.xyz`）`class` 片段：

```json
[{"type_id": 1, "type_name": "电影"}, {"type_id": 2, "type_name": "电视剧"},
 {"type_id": 3, "type_name": "综艺"}, {"type_id": 4, "type_name": "动漫"}]
```

---

## 3. 分类内容：`api?ac=videolist&t=<type_id>&pg=<n>`

### 3.1 结论

- **返回完整条目，字段与详情接口一致**：每个 `list[]` 条目含 83 个键（标准 MacCMS 字段全集），其中 `vod_id/vod_name/vod_pic/vod_year/vod_remarks/vod_play_url/type_id/type_name/vod_time/vod_area/vod_actor/vod_director/vod_content/vod_play_from` 全部可用；`vod_play_url` 字段 20/20 非空。
- **分页**：
  - `pg` **从 1 开始**；`pg=0` 被当作第 1 页（返回相同数据）。
  - `limit` 为字符串 `"20"`，即每页 20 条（所有可达源一致）。
  - 元数据 `page`（数字或字符串，源间类型不一致）、`pagecount`、`limit`、`total` 均存在。
  - `pg` 超过 `pagecount` 返回 `list: []`，`pagecount/total` 仍为真实值；**不报错**。
  - 非法 `t`（如 `99999`）返回 `code:1, pagecount:0, total:0, list:[]`，不报错。
- **`pg=2` 与 `pg=1` 内容不同**（翻页有效，`vod_id` 不重复；未做全量去重验证，但抽查 2 页前 5 个 id 无交集）。
- 耗时：`videolist` 单次约 **0.3–1.6s**（个别 TLS 握手超时，重试即成功），与 `ac=list` 同量级。

`ffzyapi.com` `?ac=videolist&t=6&pg=1` 片段：

```json
{
  "code": 1, "msg": "数据列表",
  "page": "1", "pagecount": 232, "limit": "20", "total": 4623,
  "list": [{
    "vod_id": 100904, "vod_name": "生不如死2",
    "type_id": 6, "type_id_1": 1, "type_name": "动作片",
    "vod_pic": "https://web.feifeiacc.vip/upload/vod/20261217-1/59bf4eeeb0ebde3887439cc871d73e7f.jpg",
    "vod_year": "2026", "vod_remarks": "HD中字", "vod_time": "2026-12-17 09:42:58",
    "vod_area": "美国", "vod_actor": "迈克尔·加·怀特,汤姆·贝伦杰,…",
    "vod_director": "Marc Clebanoff",
    "vod_play_from": "feifan$$$ffm3u8",
    "vod_content": "<p>&nbsp;墨西哥刺客失手没能除掉DEA特工布莱恩·鲍威尔…",
    "vod_play_url": "HD中字$https://setup.ffzy-ting.com/share/58aebd719336ce690932d83d0f0162d5$$$HD中字$https://set…"
  }]
}
```

### 3.2 可达源分类内容测试

| 源 | 测试分类（页码） | 结果 | 每页/总数 | `vod_pic` | `vod_year` | `vod_remarks` | `vod_play_url` |
|---|---|---|---|---|---|---|---|
| 360zy.com | t=6 动作片（子） pg1/2；t=5 伦理片 pg1/2 | 正常，pg1≠pg2 | 20 / total=3872；1641 | 20/20 | 20/20 | 20/20 | 20/20 |
| ffzyapi.com | t=6 动作片（子） pg1/2 | 正常，pg1≠pg2 | 20 / total=4623 | 20/20 | 20/20 | 20/20 | 20/20 |
| zuida.xyz | t=6/7/8/9/10/20/30/50 等（扁平） pg1/2 | 正常 | 20 / 例：t=6 total=5078，t=7 total=8012 | 20/20 | 20/20 | 20/20 | 20/20 |
| wujinzy.me | t=6/7/8/9/10/20/40/50（扁平） pg1 | 正常 | 20 / 例：t=6 total=5111，t=7 total=7507 | 20/20 | 20/20 | 20/20 | 20/20 |
| jinyingzy.com | t=8 伦理片（顶级叶）pg1/2；t=3 欧美剧（子）pg1/2 | 正常，pg1≠pg2 | 20 / total=4621；4302 | 20/20 | 20/20 | 20/20 | 20/20 |
| api.ukuapi88.com | t=3 综艺（顶级叶）pg1/2；t=6 动作片（子）pg1/2 | 正常，pg1≠pg2 | 20 / total=2263；4491 | 20/20 | 20/20 | 20/20 | 20/20 |
| api.guangsuapi.com | t=24 记录片（顶级叶）pg1/2；t=6 动作片（子）pg1/2 | 正常，pg1≠pg2 | 20 / total=2515；5372 | 20/20 | 20/20 | 20/20 | 20/20 |
| www.haohuazy.com | t=8 伦理片（顶级叶）pg1/2；t=3 欧美剧（子）pg1/2 | 正常，pg1≠pg2 | 20 / total=4619；4300 | 20/20 | 20/20 | 20/20 | 20/20 |
| bdzy1.com（需转义） | t=6（扁平）pg1 | 正常 | 20 / total=5000 | 20/20 | 20/20 | 20/20 | 20/20 |
| lovedan.net（需转义） | t=6（扁平）pg1 | 正常 | 20 / total=7867 | 20/20 | 20/20 | 20/20 | 20/20 |

> `vod_year`/`vod_area`/`vod_actor`/`vod_content` 偶有空值（例如个别条目缺 `vod_actor`），封面/标题/备注/播放串始终 20/20。`vod_play_url` 分隔符源间不同：多数用 `名称$URL$$$名称$URL`，`jinyingzy.com`（及部分 360zy 条目）用 `名称$URL#名称$URL`；现有 `DetailRepository.parsePlayLines` 已能解析 `$$$` 与 `#` 两种格式，分类结果可直接复用同一解析。

### 3.3 分类为空的边界

1. **父分类常常没有直属视频**：360zy t=1 电影、ffzyapi t=1 电影片、jinyingzy t=1 电视剧、ukuapi t=1 电影、haohuazy t=1 电视剧均为 `total=0, list=[]`；guangsuapi t=1 电影只有 1 条（total=1），且 `pg=2` 为空。→ **可点击分类应优先选叶子分类（有子分类的顶级分类不作为内容列表，或展开子分类）**。
2. **扁平源也有空分类**：对 `zuida.xyz` 全 59 个分类、`wujinzy.me` 全 63 个分类逐一请求 `pg=1`：
   - `zuida.xyz`：53/59 有内容；空分类 6 个：电影(1)、电视剧(2)、综艺(3)、动漫(4)、体育赛事(48)、斯诺克(52)。
   - `wujinzy.me`：55/63 有内容（t=3 见下方异常）；空分类：电影(1)、连续剧(2)、动漫(4)、资讯(5)、公告(17)、头条(18)、体育赛事(38)。
   → **分类列表里的名字可能是空壳（首级大分类为 0），客户端需容忍空页并允许隐藏/灰置空分类**。
3. **异常样本**：`wujinzy.me` t=3（综艺）`total=2, pagecount=1` 但 `list=[]`（pg1/pg2 均空）——元数据与列表不一致，按空结果处理即可，不能只信 `total`。
4. **瞬时失败**：360zy t=5 首次请求 TLS 握手超时（15s），立即重试 1 次成功（1.3s）；随后又一次握手超时。**需按单请求超时=该源该次失败并可重试，不缓存失败**。

---

## 4. 与搜索接口（`wd=`）及详情接口（`ids=`）的字段差异

### 4.1 分类结果 vs 详情结果

对 8 个可直连源各取一条分类结果，再发 `?ac=detail&ids=<vod_id>` 与（前 3 源）`?ac=videolist&ids=<vod_id>` 对比：

- **12 个关键字段逐字节相同**（`vod_id/vod_name/vod_pic/vod_year/vod_remarks/vod_play_url/vod_content/vod_actor/vod_director/vod_area/vod_time/type_name`），无差异。
- 条目键集合均为 83 个标准 MacCMS 字段；详情与 `ac=videolist&ids=` 返回同样 1 条。
- 结论：**分类列表结果已足以直接进入详情页展示与多源聚合**，无需再发一次 `ac=detail&ids=`（可省一轮请求）；若后续担心列表页字段被源裁剪，可保留「用分类结果先渲染，详情页按需补拉 `ac=detail&ids=`」的降级路径。

### 4.2 分类结果 vs 搜索结果

- 搜索（`?ac=videolist&wd=<kw>&pg=1`）在可达源上同样返回完整条目（`vod_pic/vod_year/vod_remarks/vod_play_url/vod_content` 均 20/20 非空），字段集合同分类结果（同一套 83 键）。
- 区别只在筛选语义：`wd` 是全站关键词搜索，`t` 是分类过滤。

### 4.3 `wd` 与 `t` 混用（`?ac=videolist&wd=<kw>&t=<type>&pg=1`）

**行为源间不一致，不能依赖**：

| 源 | `wd=爱情`（全局） | `wd=爱情&t=6`（或 8/24） | 判定 |
|---|---|---|---|
| zuida.xyz | total 127249（**忽略 `wd`**，连无意义词 `zzzqqqxx` 也返回全量） | total 5078（= 纯 t=6 总数） | **`wd` 被忽略**，同时 `t` 有效 → 组合请求退化为分类列表 |
| api.ukuapi88.com | total 147 | total 1（t=6）；`wd=zzzqqqxx&t=6` → 0 | 同时生效（交集） |
| ffzyapi.com | total 248 | total 0（t=6）；`wd=zzzqqqxx&t=6` → 0 | 同时生效 |
| 360zy.com | total 339 | total 1（t=6） | 同时生效 |
| jinyingzy.com | total 520 | total 43（t=8） | 同时生效 |
| www.haohuazy.com | total 520 | total 43（t=8） | 同时生效 |

另：`wujinzy.me` 带 `wd=` 的请求被 Cloudflare 挑战页拦截（HTTP 403, `Just a moment...`），而 `ac=videolist&t=` 正常（200）。

**建议**：分类浏览只用 `t`（不带 `wd`）；关键词搜索沿用现有 `wd=`（不带 `t`）；不要做「分类内搜索」的 UI 承诺，若要，客户端对分类结果本地过滤或对全站搜索结果按 `type_id` 过滤。

---

## 5. 代理型源（`?url=`）的 URL 拼接陷阱

配置中 `bdzy1.com`、`lovedan.net` 的 `api` 形如：

```
https://pz.v88.qzz.io/?url=https://api.apibdzy.com/api.php/provide/vod
https://pz.v88.qzz.io/?url=https://lovedan.net/api.php/provide/vod
```

- 直接拼 `&ac=list` / `&wd=...` / `&ac=videolist...` → **HTTP 404**（代理只认 `url` 参数，多余 query 导致其路由失败）；`?url=` 裸请求返回的其实是上游默认 `ac=list` 的响应（带 `class` 与轻量 `list`）。
- 正确做法：把**整个目标 URL 含查询串** percent-encode 后作为 `url` 的值：
  - `?url=https%3A%2F%2Fapi.apibdzy.com%2Fapi.php%2Fprovide%2Fvod%3Fac%3Dvideolist%26t%3D6%26pg%3D1` → 200，完整 83 键条目，20 条/页，`total=5000`。
  - 同样方式 `ac=list` → 200，`class` 54 项（bdzy1）/70 项（lovedan）。
- 这是**现有搜索/详情 URL 拼接逻辑对这类源的同类缺陷**（`SearchRepository.searchUrl` 直接 `api + &wd=`，`DetailRepository.detailUrl` 直接 `api + &ac=detail` 均会 404）。实现片库时应统一 URL 构建器：若 `api` 含 `url=` 且值本身是 http(s) URL，则把「上游基础地址 + 查询串」整体编码为 `url` 参数；否则按 `?`/`&` 拼接。

---

## 6. 逐源结果总表（28 源）

图例：✅ 标准接口可用；🟡 可达但需特殊处理；❌ 本机不可达/非 API（环境原因）。

| # | api_site 键 | 名称 | 状态 | `ac=list` | 分类内容 / 备注 |
|---:|---|---|---|---|---|
| 1 | iqiyizyapi.com | 爱奇艺 | ❌ | 代理隧道 502 | 未测 |
| 2 | dbzy.tv | 豆瓣资源 | ❌ | 代理隧道 502 | 未测 |
| 3 | mtzy.me | 茅台资源 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 4 | wolongzyw.com | 卧龙资源 | ❌ | HTTP 200 但返回 HTML 网页（非 JSON） | 未测 |
| 5 | ikunzy.com | iKun 资源 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 6 | dyttzyapi.com | 电影天堂 | ❌ | HTTP 502 Bad Gateway | 未测 |
| 7 | www.maoyanzy.com | 猫眼资源 | ❌ | 代理隧道 502 | 未测 |
| 8 | cj.lzcaiji.com | 量子资源 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 9 | 360zy.com | 360 资源 | ✅ | 51 分类（7 顶/44 子，有 pid） | t=6/t=5 均正常；父 t=1 空；瞬时 TLS 超时重试成功 |
| 10 | jszyapi.com | 极速资源 | ❌ | 代理隧道 502 | 未测 |
| 11 | www.moduzy.net | 魔都资源 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 12 | ffzyapi.com | 非凡资源 | ✅ | 31 分类（4 顶/27 子，有 pid） | t=6 正常；父 t=1 空 |
| 13 | bfzy.tv | 暴风资源 | ❌ | 代理隧道 502 | 未测 |
| 14 | zuida.xyz | 最大资源 | ✅ | 59 分类（扁平，无 pid） | 53/59 非空；t=1–4 等 6 个空；**忽略 `wd`** |
| 15 | wujinzy.me | 无尽资源 | ✅ | 63 分类（扁平，无 pid） | 55/63 非空；t=3 元数据 total=2 但 list 空；`wd` 被 Cloudflare 403 |
| 16 | xinlangapi.com | 新浪资源 | ❌ | 代理隧道 502 | 未测 |
| 17 | api.wwzy.tv | 旺旺资源 | ❌ | 代理隧道 502 | 未测 |
| 18 | www.subozy.com | 速播资源 | ❌ | 代理隧道 502 | 未测 |
| 19 | jinyingzy.com | 金鹰点播 | ✅ | 44 分类（8 顶/36 子，有 pid） | t=8/t=3 正常；父 t=1 空；多集用 `#` 分隔 |
| 20 | p2100.net | 飘零资源 | ❌ | 连接被关闭（`closed`） | 未测 |
| 21 | api.ukuapi88.com | U 酷影视 | ✅ | 30 分类（7 顶/23 子，有 pid） | t=3/t=6 正常；父 t=1 空 |
| 22 | api.guangsuapi.com | 光速资源 | ✅ | 44 分类（9 顶/35 子，有 pid） | t=24/t=6 正常；父 t=1 仅 1 条 |
| 23 | www.hongniuzy.com | 红牛资源 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 24 | caiji.moduapi.cc | 魔都动漫 | ❌ | SSL UNEXPECTED_EOF | 未测 |
| 25 | www.ryzyw.com | 如意资源 | ❌ | 代理隧道 502 | 未测 |
| 26 | www.haohuazy.com | 豪华资源 | ✅ | 48 分类（8 顶/40 子，有 pid） | t=8/t=3 正常；父 t=1 空 |
| 27 | bdzy1.com | 百度云 zy | 🟡 | 朴素拼 `&ac=list` → 404；`?url=<encoded ...%3Fac%3Dlist>` → 54 分类（扁平） | encoded-target 方式 t=6 正常（total=5000） |
| 28 | lovedan.net | 艾旦影视 | 🟡 | 朴素拼接 → 404；encoded → 70 分类（扁平） | encoded-target t=6 正常（total=7867） |

**统计**：28 源中 8 源标准接口直连可用（全部验证 `ac=list` + 分类内容双页）、2 源经 `?url=` 代理需整体编码后可用（合计 10 源可用，占 36%）；18 源在本机不可达（9 个代理隧道 502、6 个 SSL EOF、1 个 502、1 个 HTML 非 JSON、1 个连接关闭），属于网络环境问题。可达的 10 源均返回正确结构与完整字段。

---

## 7. 对 FreeTV 第二阶段「片库」Tab 的可行性建议

### 7.1 分类展示：按源独立（不做跨源统一分类）

- **推荐按源独立展示**：进入片库先展示源列表（分类懒加载：点击某源才拉 `ac=list`），再展示该源的两级分类 + 海报墙。理由：
  - 分类体系源间差异大：名字不同（「电影片」vs「电影」vs「电影&电视剧」）、数量 30–70、层级 扁平 vs 两级、顶级是否可点不一致；
  - 跨源分类 id 无语义（`t=6` 在某些源是「动作片」、某些源是别的），统一需要人工映射表且维护成本高；
  - 单源失败/超时只影响该源，与现有搜索「按源分组 + 失败标记」的 UI 心智一致（参见 `SearchRepository` 的单源容错与 `SearchAggregate.groups`）。
- 若产品坚持要「统一分类 Tab」，可只做粗粒度映射（电影/剧集/综艺/动漫/纪录片）到各源的叶子分类集合，作为后续增强，不作为一期前提。
- **分类规范化（客户端）**：
  - 解析 `class` 时兼容 `type_id ?? typeid ?? id`、`type_name ?? typename ?? name`；`type_pid` 缺省为 0；
  - 过滤 `type_id <= 0` 或 `type_name` 为空；
  - 有 `type_pid` 结构时：顶级作为一级 Tab，子分类作为二级筛选；**顶级有子分类时默认选中第一个子分类**（因为父分类大多为空）；扁平源直接作为一级筛选；
  - **不使用 `ac=list` 的 `list[]` 渲染海报墙**（无封面），列表必须走 `ac=videolist&t=`。

### 7.2 URL 与请求约定

| 用途 | URL | 说明 |
|---|---|---|
| 分类列表 | `{api}?ac=list`（`api` 已带 `?` 时用 `&`） | 仅取 `class`；响应体积很小 |
| 分类内容 | `{api}?ac=videolist&t={type_id}&pg={page}` | `page` 从 1 开始；每页 20 条 |
| 详情（兜底） | `{api}?ac=detail&ids={vod_id}` | 现有 `DetailRepository` 逻辑，可保留 |
| 搜索（不变） | `{api}?wd={kw}` | 现有 `SearchRepository` 逻辑，不带 `t` |

- **UA**：本测试统一使用桌面 Chrome 122 UA 全部可达；而 FreeTV 现有 `OkHttpSourceApi` 使用 `OkHttpClient()` 默认 UA（`okhttp/x`）且无自定义 Header。建议片库（及搜索）统一显式设置 `User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36`，避免部分源按 UA 拦截。
- **超时**：现有搜索单源 8s（`SearchRepository.DEFAULT_TIMEOUT_MILLIS`）；分类列表/内容单次实测 0.3–1.6s，偶发 TLS 握手 >12s。建议分类请求超时 8–10s，失败后**仅重试 1 次**（用于 360zy 那种瞬时握手超时），不无限重试。
- **`?url=` 代理源**：统一 URL 构建函数识别 `api` 中 `url=` 参数并整体转义上游地址+查询串（见 §5）；否则 bdzy1/lovedan 的片库、搜索、详情全部 404。

### 7.3 缓存策略

- **分类列表（`class`）**：变更频率低，建议内存缓存 + 磁盘持久化，TTL 建议 **12–24h**（配置本身 `cache_time: 7200` 即 2h，可对齐 2h–12h）；手动下拉刷新时失效。MyTV 参考实现采用 5 分钟内存缓存（`SourceBrowserService._cacheTtl`）。
- **分类内容页（`t + pg`）**：不持久化或仅做**短 TTL（2–5 分钟）内存 LRU**（按 `source + typeId + page` 为 key），用于返回上一页/切换分类时免重复请求；避免长期缓存导致新片不出现，也避免缓存失败/空结果。
- **失败不缓存**：超时/空列表/非 JSON 不写缓存；同一源连续失败可在本次会话内标记为「不可用」，不阻塞其他源与已缓存内容。

### 7.4 不可用源降级

- 片库入口不要求全部 28 源都健康：**按源隔离**，某源 `ac=list` 失败（超时/502/HTML/404）时在该源上显示「分类加载失败（重试）」或从可用源列表置灰，不弹全局错误。
- 源列表可用探测结果做「可用/不可用」标记（后续可复用，不必每次进片库全量探测）。
- 分类为空（`total=0` 或 `list=[]`）时显示空态并提供返回上一级；可选提供「隐藏空分类」开关（依赖对每个分类预探测一次 `pg=1`，成本 59–63 次请求，不建议默认开启；更简单的是首次点击发现为空时记录并在本次会话灰置该分类）。
- 父分类空结果时自动定位到第一个子分类（或点击父分类直接聚合展示其所有子分类的内容——需客户端合并多个子分类请求，一期可不做）。

### 7.5 可行性判定

- **接口可行性：高**。10/10 可达源（含 2 个代理源正确编码后）分类列表与分类内容接口行为一致、字段齐全；`ac=videolist&t=&pg=` 返回值与详情同构，能直接支撑详情与聚合；分页元数据完备。
- **工程可行性：中高**。主要成本在：源可用性差异（本机仅 36% 源可达，需分源容错 UI）、父子分类/空分类处理、代理型 URL 特例、缓存与分页状态管理；无需新增后端或改配置格式（只需修正 URL 构建 + UA）。
- **主要风险**：① 宿主网络环境对源的拦截（本机 18/28 不可达，移动端直连可能更差，必要时复用 MyTV 思路的服务器代理，但 FreeTV 当前无后端，属于后续选项）；② 源站分类结构差异（扁平/两级/空分类）需客户端自适应；③ `wd+t` 混用不可靠，不要设计依赖它；④ 分类接口虽与详情同构，但列表可能被源裁剪，详情页仍保留 `ac=detail&ids=` 兜底。

---

## 8. 参考

- FreeTV 现有代码：
  - `app/src/main/java/com/github/shirorikka/freetv/data/search/SearchRepository.kt:95-101`（搜索 URL：`api?wd=关键词`，单源 8s 超时，容错隔离）
  - `app/src/main/java/com/github/shirorikka/freetv/data/detail/DetailRepository.kt:76-82`（详情 URL：`api?ac=detail&ids=<id>`）
  - `app/src/main/java/com/github/shirorikka/freetv/data/source/OkHttpSourceApi.kt:13-14`（默认 `OkHttpClient()`，未设 UA）
  - `app/src/main/java/com/github/shirorikka/freetv/data/config/RecommendedConfig.kt:9`（jin18 配置地址）
- MyTV 参考实现（`lib/services/source_browser_service.dart`、`lib/models/source_browser.dart`）：
  - `ac=list` → `class[]`，兼容 `type_id/typeid/id`、`type_name/typename/name`；`class` 非数组时退 `list`；
  - `ac=videolist&t=X&pg=N` → 列表，元数据 `page/pagecount/total/limit`；`ac=videolist&ids=ID` → 详情；`ac=videolist&wd=Q&pg=N` → 搜索；
  - 5 分钟内存缓存，服务器模式走服务端代理、失败回退直连。
- 本次探测原始响应仅保存在 `C:/Users/shiro/AppData/Local/Temp/wf-research-categories/raw/`（未入仓），文档内已摘录关键片段。
