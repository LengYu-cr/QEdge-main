# 音乐接口调用文档（QQ / 酷我 / 酷狗 / 网易云 / 咪咕 / 哔哩哔哩 / 汽水 / 波点 / JOOX / 苹果音乐）

十个平台共用同一个入口 `GET|POST /api/music/{platform}`，**参数名与返回字段结构已统一**（定位主键：QQ 用 `mid`，酷我/网易云/咪咕/汽水/波点/JOOX/苹果音乐用 `id`，酷狗用 `hash`，哔哩哔哩用 `id`（BV 号）），切换平台只需换 `platform` 和 `type`。

| 平台 | `platform` | 入口 | `type` 取值形式 | 详细章节 |
| --- | --- | --- | --- | --- |
| QQ 音乐 | `qq` | `/api/music/qq` | 数字 `1`~`16`、`-1` | 一 ~ 十三 章 |
| 酷我音乐 | `kw` | `/api/music/kw` | 酷我 br，如 `2000kflac` | 第十四章 |
| 网易云音乐 | `wy` | `/api/music/wy` | 网易云 level，如 `exhigh` | 第十五章 |
| 咪咕音乐 | `mg` | `/api/music/mg` | 音质名，如 `320k` | 第十六章 |
| 酷狗音乐 | `kg` | `/api/music/kg` | 酷狗档位，如 `flac` | 第十七章 |
| 汽水音乐 | `qs` | `/api/music/qs` | `highest`（默认）/ `hi_res` / `spatial` / `higher` / `medium` / `lossless` | 第十八章 |
| 哔哩哔哩 | `bili` | `/api/music/bili` | 固定 `audio`（无音质档位） | 第十九章 |
| 波点音乐 | `bd` | `/api/music/bd` | 酷我/波点 br，如 `2000kflac` | 第二十章 |
| JOOX | `joox` | `/api/music/joox` | 音质编号 `1`~`12`，默认 `7`（320k MP3） | 见下方说明 |
| 苹果音乐 | `am` | `/api/music/am` | 无音质档位（`search` / `song` / `play`） | 第二十一章 |

> `platform` 不在上表范围内时返回 `{"code":-2,"msg":"平台不存在，可选值：qq/kw/kg/wy/mg/bili/qs/bd/joox/am"}`。

> **`type` 不对齐**：各平台各自使用本平台的音质标识，取值互不相同，切换平台时必须换成对应的值。

## 平台差异一览

| 项目 | QQ 音乐 | 酷我音乐 | 酷狗音乐 | 网易云音乐 | 咪咕音乐 |
| --- | --- | --- | --- | --- | --- |
| 歌曲 id 参数 | `mid` | `id` | `hash` | `id` | `id` |
| `select=search` | ✅ | ✅ | ✅ | ✅ | ✅ |
| `select=play` | ✅ | ✅ | ✅ | ✅ | ✅ |
| `select=lyric` | ✅ | ✅ | ✅ | ✅ | ✅ |
| `select=quality` | ✅ | ✅ | ✅ | ✅ | ✅ |
| `select=comment` | ✅ | ❌ | ✅ | ❌ | ❌ |
| `select=mv` | ✅ 带直链 | ✅ 仅元信息 | ✅ 带直链 | ❌ | ❌ |
| `select=keyword` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `select=random` | ✅ | ❌ | ✅ | ❌ | ❌ |
| `select=playlist` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `select=rank` | ❌ | ❌ | ✅ | ❌ | ❌ |
| `select=getUserInfo` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `select=getUserPlayLists` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `filename` 参数 | ✅ 生效 | 忽略 | 忽略 | 忽略 | 忽略 |
| 默认音质 | `10` MP3 320k | `2000kflac` 无损 | `128` MP3 128k | `exhigh` MP3 320k | `320k` MP3 320k |
| `adaptive` 降级目标 | `7` M4A 96k | `128kmp3` MP3 128k | 自动降级为可用最高档 | `standard` MP3 128k | `128k` MP3 128k |
| Cookie 号池 | 支持（后台「音乐 CK 号池」） | 透传 | 无需（内置凭证） | 支持（后台「音乐 CK 号池」） | 透传 |

### 哔哩哔哩 / 汽水音乐

| 项目 | 哔哩哔哩（`bili`） | 汽水音乐（`qs`） |
| --- | --- | --- |
| 歌曲 id 参数 | `id`（BV 号，兼容 `bvid` / `vid`） | `id`（19 位数字，兼容 `track_id`） |
| `select=search` | ✅ | ✅（仅首屏，无翻页） |
| `select=play` | ✅ | ✅（缺省 select） |
| `select=feed` | ❌ | ✅ 随机刷歌，返回结构同 `play`，不缓存 |
| `select=lyric` | ❌ | ✅ |
| `select=comment` | ✅（匿名仅首屏） | ✅ |
| `select=mv` | ✅ 带直链 | ❌ |
| `select=quality` | ❌ | ✅（需配置 Cookie，返回该曲真实档位） |
| `type` | 固定 `audio` | `1` 整曲 / `-1` 试听片段 |
| Cookie | 无需（自动取游客凭证 + wbi 签名） | 可选；**传了取整曲（加密），不传走免签试听** |

### 波点音乐

| 项目 | 波点音乐（`bd`） |
| --- | --- |
| 歌曲 id 参数 | `id`（与酷我 rid 相同） |
| `select=search` | ✅ 走波点自有搜索接口 |
| `select=play` | ✅ 与酷我一致（`n`+`msg` 或 `id`） |
| `select=lyric` | ✅ |
| `select=quality` | ✅ |
| `select=mv` / `comment` | ❌ |
| `type` | 波点 br，如 `2000kflac` |
| 默认音质 | `2000kflac` 无损 |
| `adaptive` 降级目标 | `128kmp3` MP3 128k |
| Cookie | 透传 |

### JOOX

| 项目 | JOOX（`joox`） |
| --- | --- |
| 歌曲 id 参数 | `id`（形如 `bLnv0PqDX_qAlIqapc+Okw==`，`+`、`==` 需 URL 编码） |
| `link` | 分享链接 `https://www.joox.com/hk/single/{id}`（search、play 均返回） |
| `select=search` | ✅ 单次约 10 条，`num` 仅做本地截断 |
| `select=play` | ✅ 支持 `id`，或 `msg` + `n` 取搜索结果第 n 条 |
| `select=lyric` | ✅ 支持 `echo=text` 输出纯文本 |
| `select=quality` | ✅ 12 档并发探测（4 路并发），返回各档真实文件大小 |
| `select=mv` / `comment` | ❌ |
| `mode` | `1` JSON（默认）/ `2` 302 跳播放地址 / `3` 仅歌曲信息 |
| `type` | 音质编号 `1`~`12`，默认 `7`（320k MP3）；目标档位不可用时自动降级，返回的 `type` 为实际命中档位。也兼容 `flac` / `320k` / `128k` / `ogg320` / `m4a96` 等别名 |
| `country` / `lang` | 默认 `hk` / `zh_TW`，参与接口签名 |
| 播放地址来源 | 移动端 `music_express` 按文件名签发 vkey（文件名 = 前缀 + songmid + 扩展名），完整音频；该接口失败时回退 track 的 `play_url_list`（未登录多为 60 秒试听，此时 `preview=true`） |
| Cookie | 透传，可选，不传也能播放完整音频 |

#### JOOX 音质表

| type | 格式 | 音质 | 前缀 | 降级顺序 | 实测（七里香） |
| --- | --- | --- | --- | --- | --- |
| `1` | M4A | 24k | `C100` | 1→2→3→4 | 1.81MB |
| `2` | M4A | 48k | `C200` | 2→3→4 | 1.81MB |
| `3` | M4A | 96k | `C400` | 3→4 | 3.64MB |
| `4` | MP3 | 128k | `M500` | 4 | 4.79MB |
| `5` | M4A | 192k | `C600` | 5→3→4 | 7.21MB |
| `6` | OGG | 192k | `O600` | 6→8→7→4 | 7.08MB |
| `7` | MP3 | 320k | `M800` | 7→4 | 11.97MB |
| `8` | OGG | 320k | `O800` | 8→7→4 | 11.99MB |
| `9` | FLAC | 无损 | `F000` | 9→7→4 | 35.85MB |
| `10` | FLAC | Hi-Res | `RS01` | 10→9→7→4 | 三首实测均 403/404，自动降级 |
| `11` | FLAC | 臻品全景声 | `Q0M0` | 11→9→7→4 | hifi 曲目可取（25MB，`fLaC` 校验通过）；老歌 403，自动降级 |
| `12` | FLAC | 臻品母带 | `AIM` | 12→9→7→4 | 实测 401/403，自动降级 |

> 实测结论（2026-11）：
> - 可用：`C100`（新歌可能 404）、`C200`、`C400`、`C600`、`M500`、`M800`、`O600`、`O800`、`F000`、`Q0M0`
> - 不可用：`O400`、`O801`、`RS01`、`RS02`（部分曲目）、`AI00`、`AIM`、`Q000`、`Q001`、`Q003` —— 即使 `music_express` 签发了 vkey，CDN 也返回 401/403，因此未单列类型的这些前缀不做支持，进降级链兜底
> - 首字节校验：`Q0M0`/`F000` = `fLaC`，`O800` = `OggS`，`C600` = `ftypmp42`，`M800` = `ID3`，均为未加密原始音频

> 高音质档位是否可用取决于曲目本身（与 `has_hq` / `has_hifi` 相关）；`qualities` 里的 `available` 固定为 `true`，`size` 为实测文件大小（探测失败时为 `0`）。播放时若目标档位文件不可用，会按上表降级顺序自动回退。

```http
http://127.0.0.1:8080/api/music/joox?select=search&msg=晴天
http://127.0.0.1:8080/api/music/joox?select=play&id=bLnv0PqDX_qAlIqapc%2BOkw%3D%3D
http://127.0.0.1:8080/api/music/joox?select=play&msg=晴天&n=2&type=9
http://127.0.0.1:8080/api/music/joox?select=play&id=bLnv0PqDX_qAlIqapc%2BOkw%3D%3D&type=7
http://127.0.0.1:8080/api/music/joox?select=quality&id=bLnv0PqDX_qAlIqapc%2BOkw%3D%3D
http://127.0.0.1:8080/api/music/joox?select=lyric&id=bLnv0PqDX_qAlIqapc%2BOkw%3D%3D&echo=text
```


### 苹果音乐

| 项目 | 苹果音乐（`am`） |
| --- | --- |
| 歌曲 id 参数 | `id`（Apple Music 的 adamId，纯数字） |
| `select=search` | ✅ `msg` 关键词，`num` 最大 25，`page` 换算 offset |
| `select=song` | ✅ 单曲详情（名称/歌手/专辑/封面/时长/ISRC），`detail` 为别名 |
| `select=play` | ✅ 返回 FairPlay 加密直链（HLS 母带优先，`.m4p` 兜底），由调用方自行解密 |
| `select=lyric` / `quality` / `mv` / `comment` | ❌ |
| `country` | 曲库地区，默认 `us`（`storefront` 为别名）；`cn` 曲库搜索返回空，建议 `us` / `jp` / `hk` / `tw` |
| `echo` | `text` 时 `search` 输出 `1. 歌名 - 歌手` 多行文本 |
| 凭证 | 无需用户 Cookie，服务端自动抓取并缓存 developer token |

## API Key 鉴权（可选）

管理员在后台「音乐接口 - API Key 管理」中开启 **Key 验证** 后，上述所有接口都须携带有效 Key；关闭时无需 Key。

- 用户入口：账号中心 → 「音乐接口 API Key」自助生成，Key 明文只在生成时展示一次。
- 携带方式（二选一）：
  - 请求头：`X-API-Key: mk_xxx`
  - 参数：`key=mk_xxx`（`apikey` 亦可）
- 校验失败返回 HTTP 401：`{"code":-1,"msg":"缺少 API Key..."}` 或 `{"code":-1,"msg":"API Key 无效或已停用"}`。
- Key 生成数量受管理员设置的总默认上限与单用户上限约束。

**自带 Cookie 免 Key**：管理端开启「自带 Cookie 免 Key」后（默认开启），QQ（`qq`）、网易云（`wy`）与酷狗（`kg`）支持在请求里传自己的 `cookie` 参数，视为自备账号，此时**不校验 API Key、也不扣费**（限流按客户端 IP 计数）。不带 `cookie` 或调用其他音源时仍需 Key；关闭该开关后所有请求一律校验 Key。自带 Cookie 的请求不参与结果缓存，避免把某个账号的签名直链复用给其他调用方。

**Cookie 优先与回退**：带 Cookie 的请求会**先用调用方自己的账号点歌**。成功即返回且不计费；失败时如果同时带了有效 API Key，则回退到服务器号池并正常校验、计费；只带 Cookie 没带 API Key 时直接返回 `{"code":-1,"msg":"Cookie 无效或已过期，请重新登录后重试，或携带有效 API Key"}`（HTTP 401）。

**自带 Cookie 自动入池**：QQ / 网易云 / 酷狗请求携带 `cookie` 且**用自己的账号点歌成功**（`select=play`，业务码 0 或 302 跳转）后，服务端会把该 Cookie 解析出的账号写入「音乐 CK 号池」；同一账号已存在时更新 Cookie 与 musickey，不新增重复记录。回退到号池成功的请求不会写入自带 Cookie。解析要求：QQ 需含 `uin`/`wxuin` 与 `qm_keyst`/`qqmusic_key`（顺序不限），网易云需含 `deviceId`/`_ntes_nuid`/`NMTID`/`__csrf` 之一，酷狗需含 `kg_token` 与 `kg_userid`（或传抓包链接）。

入池前还会做会员校验，不满足只记日志、不写入号池：

- **QQ 音乐**：必须是超级会员（`iSuperVip=1`），且 `superEndTime` 在 **6 个月之后**；
- **网易云**：必须是黑胶会员（会员接口的 `associator` / `redplus`），且到期时间在 **6 个月之后**；
- **酷狗**：必须是超级 VIP（`vip_type=6`），且到期时间在 **6 个月之后**；只认**标准版（appid=1005）**的 token，概念版 / 大字版（appid=3116/3166）账号会因 token 不匹配而跳过。

---

## 音质总表

### QQ 音乐（`type` = 数字）

| type | 格式 | 音质 | 代号 | 备注 |
| --- | --- | --- | --- | --- |
| `1` | OGG | 96k | `O400` | |
| `2` | OGG | 192k | `O600` | |
| `3` | OGG | 320k | `O800` | |
| `4` | OGG | 640k | `O801` | 实测可用 |
| `5` | OGG | 臻品全景声 3.0 | `Q003` | 实测可用 |
| `6` | M4A | 48k | `C200` | |
| `7` | M4A | 96k | `C400` | `adaptive` 降级目标 |
| `8` | M4A | 192k | `C600` | |
| `9` | MP3 | 128k | `M500` | |
| `10` | MP3 | 320k | `M800` | **默认** |
| `-1` | MP3 | 试听 | `RS02` | 约 60 秒片段 |
| `12` | FLAC | 无损 | `F000` | |
| `13` | FLAC | Hi-Res | `RS01` | 样本中未见有此档的歌 |
| `14` | FLAC | 臻品母带 | `AI00` | filename 用 `vs[3]` |
| `15` | FLAC | 臻品全景声 1.0 | `Q000` | 实测可用 |
| `16` | FLAC | 臻品全景声 2.0 | `Q001` | 实测可用 |

### 酷我音乐（`type` = br 字符串）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `100kogg` | OGG | 96k | |
| `192kogg` | OGG | 192k | |
| `300kogg` | OGG | 320k | |
| `48kaac` | M4A | 48k | 酷我只有 48k 一档 AAC |
| `128kmp3` | MP3 | 128k | |
| `320kmp3` | MP3 | 320k | |
| `2000kflac` | FLAC | 无损 | **默认** |
| `20900kmflac` | FLAC | 臻品母带 | 加密文件，响应含 `ekey`；部分歌曲无此档 |
| `20201kmflac` | FLAC | 臻品全景声 2.0 | 加密文件，响应含 `ekey` |
| `20501kmflac` | FLAC | 臻品全景声 5.1 | 加密文件，响应含 `ekey` |
| `24000kmgg` | MGG | 臻品全景声 7.1.4 | 加密文件，响应含 `ekey` |
| `25000kmmp4` | MMP4 | DTS:X 全景声 | 加密文件，响应含 `ekey` |

### 波点音乐（`type` = br 字符串）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `2000kflac` | FLAC | 无损 | **默认** |
| `20900kmflac` | FLAC | 臻品母带 | 加密文件，响应含 `ekey` |
| `20201kmflac` | FLAC | 臻品全景声 2.0 | 加密文件，响应含 `ekey` |
| `20501kmflac` | FLAC | 臻品全景声 5.1 | 加密文件，响应含 `ekey` |
| `24000kmgg` | MGG | 臻品全景声 7.1.4 | 加密文件，响应含 `ekey` |
| `25000kmmp4` | MMP4 | DTS:X 全景声 | 加密文件，响应含 `ekey` |
| `320kmp3` | MP3 | 320k | |
| `128kmp3` | MP3 | 128k | `adaptive` 降级目标 |
| `100kogg` | OGG | 96k | |
| `48kaac` | M4A | 48k | |

### 酷狗音乐（`type` = 档位字符串）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `128` | MP3 | 128k | **默认** |
| `320` | MP3 | 320k | |
| `flac` | FLAC | 无损 | |
| `hires` | FLAC | Hi-Res | 原生档位 `high` |
| `super` | DFF | DSD 母带 | 原生档位 `super`，需超级 VIP |
| `dolby_768` | MP4 | 杜比全景声 768k | 原生档位 `dolby_768` |
| `dolby_640` | MP4 | 杜比全景声 640k | 原生档位 `dolby_640` |
| `dolby_448` | MP4 | 杜比全景声 448k | 原生档位 `dolby_448` |
| `viper_tape` | FLAC | 蝰蛇母带 | 需**标准版（appid=1005）超级 VIP**，仅部分歌曲有 |
| `viper_clear` | FLAC | 蝰蛇超清 | 需标准版超级 VIP |
| `viper_hifi` | FLAC | 蝰蛇Hifi | 需标准版超级 VIP |
| `viper_atmos` | FLAC | 蝰蛇全景声 | 需标准版超级 VIP，返回 FLAC |
| `dolby` | 多声道 | 杜比全景声 | 原生档位 `dolby`（eac3/mp4），需超级 VIP |

### 网易云音乐（`type` = level 字符串）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `standard` | MP3 | 128k | |
| `higher` | MP3 | 192k | |
| `exhigh` | MP3 | 320k | **默认** |
| `lossless` | FLAC | 无损 | |
| `hires` | FLAC | Hi-Res | |
| `jyeffect` | FLAC | 高清环绕声 | |
| `sky` | FLAC | 沉浸环绕声 | 多数曲目回落 `jyeffect` |
| `vivid` | AV3A | Audio Vivid 臻音全景声 | |
| `dolby` | FLAC | 杜比全景声 | 实测回落 `vivid` |
| `jymaster` | FLAC | 超清母带 | |

### 咪咕音乐（`type` = 音质名）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `128k` | MP3 | 128k | |
| `320k` | MP3 | 320k | **默认** |
| `flac` | FLAC | 无损 | |
| `flac24bit` | FLAC | Hi-Res | |
| `hires` | FLAC | Hi-Res | 同 `flac24bit` |
| `atmos` | WAV | 全景声 | |
| `master` | WAV | 母带 | 实测多数歌曲无此档 |

---

## 一、通用约定

本章及后续第十三章均为 **QQ 音乐**（`/api/music/qq`）的说明；酷我、酷狗、网易云、咪咕见第十四 ~ 十七章。

- 接口地址：`GET|POST /api/music/{platform}?select=...`
- 测试地址：`http://127.0.0.1:8080/api/music/qq`
- 支持的 `select`：`search`、`play`、`lyric`、`quality`、`comment`、`mv`、`keyword`、`random`、`playlist`、`getUserInfo`、`getUserPlayLists`（全部，**大小写不敏感**）

| 项目 | 说明 |
| --- | --- |
| 请求方式 | GET / POST |
| 参数位置 | 统一走 URL 查询参数（`?key=value`） |
| 编码 | UTF-8，中文参数请做 URL 编码 |
| 响应格式 | JSON（`Content-Type: application/json; charset=utf-8`） |
| 跨域 | 由网关 `web.cors.allowed_origins` 统一配置，默认不放开 |

### 通用参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | 接口类型，见下表，**大小写不敏感**；汽水音乐（`qs`）缺省为 `play` |
| `echo` | 否 | `json` | 输出格式。`text` 仅 `search`、`lyric` 支持 |
| `cookie` | 否 | — | 指定本次请求使用的 Cookie；不传时 QQ / 网易云从后台「音乐 CK 号池」**随机**取一条。随机取会导致搜索结果有差异，需要结果稳定请固定传入。QQ 音乐会按该 Cookie 对应账号的会员权益获取播放地址，自带超级会员 Cookie 可直接使用高音质 |
| `tenantId` | 否 | `default` | 号池所属租户，仅在未传 `cookie` 且平台为 `qq` / `wy` 时生效 |

### select 取值

| 值 | 功能 | 说明 |
| --- | --- | --- |
| `search` | 搜索歌曲列表 | 默认值（汽水音乐除外） |
| `play` | 点歌（取播放直链） | |
| `feed` | 随机刷歌（发现页推荐里随机取一首） | 汽水音乐专属，返回结构同 `play` |
| `lyric` | 获取歌词 | |
| `quality` | 查看音质（各档位文件大小） | |
| `comment` | 获取热门评论 | |
| `mv` | 获取 MV 播放地址 | |
| `keyword` | 智能检索（搜索联想） | |
| `random` | 随机歌曲（榜单/歌单里随机一首） | 只返回歌曲详情，直链走 `play` |
| `playlist` | 歌单解析（歌单元信息 + 歌曲列表） | `num` 默认 `0` = 全部 |
| `getUserInfo` | 查用户主页资料 | `uin` 必填 |
| `getUserPlayLists` | 查用户收藏歌单列表 | `uin` 必填 |

### 通用错误码

| code | msg | 出现场景 |
| --- | --- | --- |
| `0` | 获取成功 | 成功 |
| `-1` | 未搜索到相关内容 | `search` 无结果 |
| `-1` | 暂无歌词 | `lyric` 该曲无歌词 |
| `-1` | 获取歌单失败，请检查id是否错误 | `random` / `playlist` 歌单拉取失败 |
| `-2` | 请输入 xxx 参数 | 缺少必填参数 |
| `-2` | 缺少id参数 | `random` / `playlist` 的 `mode=Share` 未传 `id` |
| `-2` | mode参数错误，仅支持Top/Share | `random` / `playlist` 的 `mode` 传了其他值 |
| `-3` | 服务器出错，请稍后重试! | `search` 上游异常 |
| `-3` | 获取失败 | `lyric` / `comment` 上游异常 |
| `-3` | 检索关键词失败 | `keyword` 上游异常 |
| `-3` | 获取失败，没有获取到对应的QQ音乐用户 | `getUserPlayLists` 搜不到该 uin |
| `-4` | 序号错误 | `play` 的 `n` 超出搜索结果范围 |
| `-4` | 未知错误 | `getUserInfo` 主页接口异常 |
| `-4` | 上游返回的错误信息 | `getUserPlayLists` 主页接口异常 |
| `-5` | select参数出错 | `select` 传了不支持的值 |
| `-5` | Ta还没有收藏歌单，或主页开启了隐私对陌生人不可见 | `getUserPlayLists` 无歌单数据 |
| `-6` | 音乐获取失败，可能是音质太高或不存在，切换其他音质后试试 | `play` 拿不到播放地址 |
| `-7` | 获取失败，可能存在版权问题 | `play` / `quality` 歌曲详情取不到 |
| `-7` | 获取失败，该歌曲没有MV | `mv` 无 MV 或拿不到地址 |
| `-7` | 获取失败，缺少歌曲id | `comment` 详情里没有 id |

> 通用错误码是各接口共享的一套编号，同一个 code 在不同接口下的 msg 可能不同，判断时**以 msg 为准更稳妥**。

---

## 二、search 搜索歌曲列表

按关键词搜索歌曲。

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `num` | 否 | `20` | 每页数量。**上限 50**，超过按 50 处理；传 ≤0 按 20 处理 |
| `page` | 否 | `1` | 页码，从 1 开始 |
| `echo` | 否 | `json` | `text` 时返回纯文本列表 |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=search&msg=晴天&num=2&page=1
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "title": "晴天",
            "song": "晴天",
            "singer": "周杰伦",
            "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000000MkMni19ClKG.jpg",
            "mid": "0039MnYb0qxYhV",
            "mv_vid": "w0026q7f01a",
            "media_mid": "003Qui1q2u1Zho",
            "album_mid": "000MkMni19ClKG",
            "link": "https://i2.y.qq.com/n3/other/pages/playsong/index.html?songmid=0039MnYb0qxYhV",
            "album_name": "叶惠美"
        }
    ]
}
```

### 字段说明

| 字段 | 说明 |
| --- | --- |
| `num` | 序号，从 1 开始（`play` 的 `n` 参数就是用它定位） |
| `title` | 歌曲标题（含 Live 等后缀） |
| `song` | 歌曲名 |
| `singer` | 歌手，多个用 `,` 分隔 |
| `cover` | 封面图 |
| `mid` | **歌曲 mid**，点歌/歌词/评论/MV 的核心参数 |
| `mv_vid` | MV 的 vid，可直接给 `select=mv` 用；无 MV 时为空 |
| `media_mid` | 音频文件 mid，内部拼接 filename 用 |
| `album_mid` | 专辑 mid |
| `link` | QQ 音乐 H5 播放页地址 |
| `album_name` | 专辑名 |

### text 模式

```
http://127.0.0.1:8080/api/music/qq?select=search&msg=晴天&num=2&echo=text
```

```
1、晴天——周杰伦·叶惠美
2、晴天——Lucky小爱·晴天 (深情版)
```

> 上面的 text 示例与本节 JSON 示例不是同一次请求，第 2 条因此不同（原因见下方注意事项）。

失败时（如无结果）直接输出 msg 文本，例如 `未搜索到相关内容`。

### 注意事项

- **搜索结果与 Cookie 相关**：不传 `Cookie` 时每次从 ck 池随机取，同一关键词的返回可能有差异（实测固定同一条 ck 连查 3 次结果一致，随机换 ck 时第 2 条结果会变）。要结果稳定请固定传 `Cookie`。
- `num` 上限 50，超过按 50 处理 —— 上游 `num_per_page > 50` 会直接返回空列表。
- text 模式下 `num` 只影响输出条数，不改变其它行为。

---

## 三、play 点歌

定位歌曲并返回播放直链。支持两种定位方式：`mid`，或 `msg` + `n`。

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `mid` | 二选一 | — | 歌曲 mid |
| `msg` | 二选一 | — | 搜索关键词，配合 `n` 使用 |
| `n` | 二选一 | `0` | 序号，从 1 开始，取搜索结果第 n 首 |
| `type` | 否 | `10` | 音质编号（数字），见下方对照表；非法值自动回落到 `10` |
| `filename` | 否 | — | 直接指定 vkey 文件名，指定后跳过内部拼接 |
| `adaptive` | 否 | — | 传 `1` 时，获取失败会自动降级为 `type=7`（M4A 96k）重试一次。注意：母带（`14`）失败也会降到 `7`，落差较大 |

### 音质编号对照表（type）

按容器格式分组，组内音质从低到高。

| type | 格式 | 音质 | 代号 | 备注 |
| --- | --- | --- | --- | --- |
| `1` | OGG | 96k | `O400` | |
| `2` | OGG | 192k | `O600` | |
| `3` | OGG | 320k | `O800` | 部分歌曲 CDN 上无此文件 |
| `4` | OGG | 640k | `O801` | 实测可用 |
| `5` | OGG | 臻品全景声 3.0 | `Q003` | 实测可用 |
| `6` | M4A | 48k | `C200` | |
| `7` | M4A | 96k | `C400` | `adaptive` 降级目标 |
| `8` | M4A | 192k | `C600` | |
| `9` | MP3 | 128k | `M500` | |
| `10` | MP3 | 320k | `M800` | **默认** |
| `-1` | MP3 | 试听 | `RS02` | 约 60 秒试听片段 |
| `12` | FLAC | 无损 | `F000` | |
| `13` | FLAC | Hi-Res | `RS01` | 样本中未见有此档的歌 |
| `14` | FLAC | 臻品母带 | `AI00` | ⚠️ 拼接用 `vs[3]`，**不是** `media_mid` |
| `15` | FLAC | 臻品全景声 1.0 | `Q000` | 实测可用 |
| `16` | FLAC | 臻品全景声 2.0 | `Q001` | 实测可用 |

> **`4`、`5`、`13`、`15`、`16` 是特殊档位**：歌曲没有对应资源时，接口**仍会返回一个地址**，
> 但文件实际是 404。代码内已对这几档做一次 HEAD 校验，无资源会按失败返回 `-6`，不会给出坏链接。
>
> 以《晴天》实测：`4`（OGG 640k）、`5`（全景声 3.0）、`15`/`16`（全景声 1.0/2.0）都能取到真实文件；
> `13`（Hi-Res）在 48 首样本歌里都没有资源，能否取到取决于歌曲本身。
>
> 这几档的 filename **同样用 `media_mid` 拼接**，服务端会自动换成该档专属的 `vs` mid。

> 除 `type=14` 外，filename 均为 `前缀 + media_mid + 扩展名`，例如 `M800` + `003Qui1q2u1Zho` + `.mp3`。
>
> `type=14`（臻品母带）特殊：用详情接口 `vs` 数组里的 `vs[3]` 代替 `media_mid`，例如 `AI00` + `001diEF43yBtZk` + `.flac`。
>
> 另外，`type=14` 走 `msg+n` 定位时，因为搜索结果里没有 `vs`，内部会额外补调一次歌曲详情。

### 请求示例

按 mid：

```
http://127.0.0.1:8080/api/music/qq?select=play&mid=0039MnYb0qxYhV&type=10
```

臻品母带（`type=14`）：

```
http://127.0.0.1:8080/api/music/qq?select=play&mid=0039MnYb0qxYhV&type=14
```

按关键词 + 序号：

```
http://127.0.0.1:8080/api/music/qq?select=play&msg=晴天&n=1&type=12
```

指定 filename（跳过拼接，用于特殊档位）：

```
http://127.0.0.1:8080/api/music/qq?select=play&mid=0039MnYb0qxYhV&filename=C400003Qui1q2u1Zho.m4a
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "10",
    "data": {
        "num": 1,
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000000MkMni19ClKG.jpg",
        "mid": "0039MnYb0qxYhV",
        "mv_vid": "w0026q7f01a",
        "media_mid": "003Qui1q2u1Zho",
        "album_mid": "000MkMni19ClKG",
        "album_name": "叶惠美",
        "music": "http://aqqmusic.tc.qq.com/M800003Qui1q2u1Zho.mp3?guid=7982463958&vkey=...&uin=3267007694&fromtag=123093&API=your-domain.com",
        "link": "https://i2.y.qq.com/n3/other/pages/playsong/index.html?songmid=0039MnYb0qxYhV"
    }
}
```

### 字段说明（除与 search 相同者外）

| 字段 | 说明 |
| --- | --- |
| `type` | 实际生效的音质编号（字符串，注意是 `"10"` 不是 `10`） |
| `data.music` | **播放直链**，末尾带 `&API=your-domain.com` 标记，域名自动取当前请求 Host |
| `data.num` | `mid` 方式固定为 1；`n` 方式为传入的 n |

### 注意事项

- `music` 里的 `vkey` **有时效**，拿到后应尽快使用，不要长期缓存。
- `music` 的域名由上游返回，目前实测为 `aqqmusic.tc.qq.com`，不要写死。
- 传 `mid` 和 `msg+n` 同时存在时，**优先走 `msg+n`**。
- 找不到歌曲时 `data` 为 `null`，`type` 仍会回显。

### 失败示例

```json
{
    "code": -4,
    "msg": "序号错误",
    "type": "10",
    "data": null
}
```

---

## 四、lyric 歌词

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `mid` | 是 | — | 歌曲 mid |
| `echo` | 否 | `json` | `text` 时直接输出 LRC 文本 |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=lyric&mid=0039MnYb0qxYhV
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "mid": "0039MnYb0qxYhV",
        "lyric": "[ti:晴天]\n[ar:周杰伦]\n[al:叶惠美]\n[by:]\n[offset:0]\n[00:00.00]晴天 - 周杰伦 (Jay Chou)\n[00:02.25]词：周杰伦\n..."
    }
}
```

### text 模式

```
http://127.0.0.1:8080/api/music/qq?select=lyric&mid=0039MnYb0qxYhV&echo=text
```

直接输出 LRC 原文（带 `\n` 换行）。

> **注意**：text 模式下如果取不到歌词，输出为**空字符串**（不会给出任何提示），需要自行判断为空。

### 注意事项

- 返回的是标准 **LRC** 格式，时间轴形如 `[00:02.25]`。
- 上游歌词接口对 `Referer` 有校验，代码内已处理，调用方不需要额外传。
- 该接口无翻唱/翻译歌词，只返回原文。

---

## 五、quality 查看音质

返回一首歌**各档位的文件大小**，用于先查再点（决定用哪个 `type`）。

### 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `mid` | 是 | 歌曲 mid |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=quality&mid=0039MnYb0qxYhV
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000000MkMni19ClKG.jpg",
        "mid": "0039MnYb0qxYhV",
        "media_mid": "003Qui1q2u1Zho",
        "mv_vid": "w0026q7f01a",
        "album_mid": "000MkMni19ClKG",
        "album_name": "叶惠美",
        "qualities": [
            { "type": 1,  "name": "OGG 96k",   "prefix": "O400", "ext": "ogg",  "size": 2927865,   "available": true },
            { "type": 2,  "name": "OGG 192k",  "prefix": "O600", "ext": "ogg",  "size": 5860576,   "available": true },
            { "type": 3,  "name": "OGG 320k",  "prefix": "O800", "ext": "ogg",  "size": 10331568,  "available": true },
            { "type": 4,  "name": "OGG 640k",  "prefix": "O801", "ext": "ogg",  "size": 23183008,  "available": true },
            { "type": 5,  "name": "臻品全景声 3.0", "prefix": "Q003", "ext": "ogg",  "size": 36638639,  "available": true },
            { "type": 6,  "name": "M4A 48k",   "prefix": "C200", "ext": "m4a",  "size": 1642440,   "available": true },
            { "type": 7,  "name": "M4A 96k",   "prefix": "C400", "ext": "m4a",  "size": 3283546,   "available": true },
            { "type": 8,  "name": "M4A 192k",  "prefix": "C600", "ext": "m4a",  "size": 6519764,   "available": true },
            { "type": 9,  "name": "MP3 128k",  "prefix": "M500", "ext": "mp3",  "size": 4317292,   "available": true },
            { "type": 10, "name": "MP3 320k",  "prefix": "M800", "ext": "mp3",  "size": 10792943,  "available": true },
            { "type": -1, "name": "试听",       "prefix": "RS02", "ext": "mp3",  "size": 960887,    "available": true },
            { "type": 12, "name": "无损 FLAC",  "prefix": "F000", "ext": "flac", "size": 55397039,  "available": true },
            { "type": 13, "name": "Hi-Res",    "prefix": "RS01", "ext": "flac", "size": 0,         "available": false },
            { "type": 14, "name": "臻品母带",   "prefix": "AI00", "ext": "flac", "size": 186980254, "available": true },
            { "type": 15, "name": "臻品全景声 1.0", "prefix": "Q000", "ext": "flac", "size": 31168013,  "available": true },
            { "type": 16, "name": "臻品全景声 2.0", "prefix": "Q001", "ext": "flac", "size": 80437198,  "available": true }
        ]
    }
}
```

### qualities 字段说明

| 字段 | 说明 |
| --- | --- |
| `type` | 音质编号，直接用作 `select=play` 的 `type` |
| `name` | 音质名称（格式 + 码率） |
| `prefix` | filename 前缀 |
| `ext` | 文件扩展名 |
| `size` | 文件大小（字节），不可用时为 `0` |
| `available` | `size > 0` 即 true |

### 注意事项

- 除 `type=3` 和 `type=14` 外，各档大小均取自上游详情接口的 `size_*` 独立字段，**实测与真实文件字节数一致**。
- `type=3`（OGG 320k）**没有独立字段**，取自 `size_new[3]`；已确认部分歌曲该值非零但 CDN 上并无文件（点歌会拿到 404）。**该档仅供参考，其余档位可信。**
- `type=14`（臻品母带）的大小取自 `size_new[0]`，实测与真实文件字节数一致；但母带的 filename 要用 `vs[3]` 而不是 `media_mid`，**该下标目前只在少数歌曲上验证过，不保证通用**。
- `type=13`（Hi-Res）的大小取自 `size_hires` 字段，其余原有各档也都取自对应的 `size_*` 字段。
- **`type=4`、`5`、`15`、`16`**（OGG 640k / 臻品全景声）接口**没有对应的 `size_*` 字段**，代码会对这几档**各发一次 vkey + HEAD** 实测探测大小，因此调用会比只查字段慢一些。
- `size` 是文件大小不是时长，`-1` 试听档通常约 960 KB。

---

## 六、comment 获取热门评论

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `mid` | 是 | — | 歌曲 mid |
| `num` | 否 | `20` | 每页条数。**上限 20**，超过按 20 处理 |
| `page` | 否 | `0` | 页码，**从 0 开始**（与 `search` 的 page 不同） |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=comment&mid=0039MnYb0qxYhV&num=20&page=0
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "mid": "0039MnYb0qxYhV",
        "total": 331939,
        "list": [
            {
                "num": 1,
                "avatar": "https://thirdwx.qlogo.cn/mmopen/vi_32/D1UMzQia6HMYXtvDsOibfAevo.../132",
                "nick": "Cheer",
                "content": "虽然叫晴天，但整个故事都在下雨、",
                "praise_num": 263359,
                "time": "2016-10-07 10:46:17"
            }
        ]
    }
}
```

### 字段说明

| 字段 | 说明 |
| --- | --- |
| `total` | 该歌曲评论总数 |
| `list[].num` | 本页内序号 |
| `list[].avatar` | 头像 |
| `list[].nick` | 昵称 |
| `list[].content` | 评论内容 |
| `list[].praise_num` | 点赞数 |
| `list[].time` | 发布时间，格式 `Y-m-d H:i:s` |

### 注意事项

- `num` 超过 20 上游会**直接返回空**，代码内已钳制到 20。
- 内部会先用 `mid` 调一次歌曲详情换取**歌曲 id**（评论接口只认 id），所以比其它接口多一次上游请求。

---

## 七、mv 获取 MV 播放地址

### 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `mid` | 二选一 | 歌曲 mid，内部自动解析出 MV vid |
| `vid` | 二选一 | MV vid，可直接用 `search` 返回的 `mv_vid`，指定后省一次请求 |

### 请求示例

按 mid：

```
http://127.0.0.1:8080/api/music/qq?select=mv&mid=0039MnYb0qxYhV
```

按 vid：

```
http://127.0.0.1:8080/api/music/qq?select=mv&vid=w0026q7f01a
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "mv_vid": "w0026q7f01a",
        "name": "晴天",
        "cover": "http://y.gtimg.cn/music/photo_new/T015R640x360M10300061J2t0b0PPW.jpg",
        "url": "https://mv6.music.tc.qq.com/.../qmmv_xxx.f9844.mp4?fname=qmmv_xxx.f9844.mp4",
        "size": 124654265,
        "list": [
            { "index": 1, "size": 14342755,  "url": "https://mv6.music.tc.qq.com/...f9814.mp4" },
            { "index": 2, "size": 28316109,  "url": "https://mv6.music.tc.qq.com/...f9824.mp4" },
            { "index": 3, "size": 59634794,  "url": "https://mv6.music.tc.qq.com/...f9834.mp4" },
            { "index": 4, "size": 124654265, "url": "https://mv6.music.tc.qq.com/...f9844.mp4" },
            { "index": 5, "size": 74066607,  "url": "https://mv6.music.tc.qq.com/...f9864.mp4" }
        ]
    }
}
```

### 字段说明

| 字段 | 说明 |
| --- | --- |
| `mv_vid` | MV 的 vid |
| `name` | MV 名称 |
| `cover` | MV 封面 |
| `url` | 默认地址，取 `list` 中**文件最大**（清晰度最高）的一档 |
| `size` | 默认地址对应的文件大小 |
| `list[].index` | 上游档位下标（`0` 档无地址，已过滤掉） |
| `list[].size` | 该档文件大小 |
| `list[].url` | 该档播放地址 |

### 注意事项

- 实测档位大小顺序并非单调递增：`[1] < [2] < [3] < [5] < [4]`，**最大档是 `index=4`**，所以默认按 size 取最大而不是取最后一个。
- 需要指定清晰度时，直接从 `list` 里自行挑对应 `url`。
- 该歌曲无 MV，或 vid 解析不到时返回 `-7`。

---

## 八、keyword 智能检索（搜索联想）

比 `search` 更轻，适合做搜索框下拉联想。一次返回歌曲 / 歌手 / 专辑 / MV 四组结果。

### 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `msg` | 是 | 关键词 |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=keyword&msg=周杰伦
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": [
            { "num": 1, "docid": "97773", "id": "97773", "mid": "0039MnYb0qxYhV", "name": "晴天", "singer": "周杰伦" }
        ],
        "singer": [
            {
                "num": 1, "docid": "4558", "id": "4558", "mid": "0025NhlN2yWrP4",
                "name": "周杰伦", "singer": "周杰伦",
                "pic": "http://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg"
            }
        ],
        "album": [
            {
                "num": 1, "docid": "60671", "id": "60671", "mid": "0024bjiL2aocxT",
                "name": "十一月的萧邦", "singer": "周杰伦",
                "pic": "http://y.gtimg.cn/music/photo_new/T002R180x180M0000024bjiL2aocxT_5.jpg"
            }
        ],
        "mv": [
            { "num": 1, "docid": "293791", "id": "293791", "mid": "00061J2t0b0PPW", "name": "晴天", "singer": "周杰伦", "vid": "w0026q7f01a" }
        ]
    }
}
```

### 字段说明

四组结构一致，公共字段：

| 字段 | 说明 |
| --- | --- |
| `num` | 组内序号（本接口新增，其余字段原样透传上游） |
| `docid` / `id` | 上游文档 id |
| `mid` | 该项的 mid |
| `name` | 名称（歌名 / 歌手名 / 专辑名 / MV 名） |
| `singer` | 歌手 |
| `pic` | 图片，仅 `singer`、`album` 有 |
| `vid` | MV vid，仅 `mv` 组有 |

### 注意事项

- 各组结果数量有限（实测约 2~4 条），是**联想建议**不是完整搜索，完整列表请用 `select=search`。
- `song` 组没有封面字段。

---

## 九、random 随机歌曲

从官方榜单（Top）或自建歌单（Share）里随机取一首歌，返回歌曲详情。只返回详情、不返回直链，播放仍走 `select=play`。

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `mode` | 否 | `Top` | `Top` 官方榜单 / `Share` 自建歌单，不区分大小写 |
| `id` | `Top` 否 / `Share` 是 | — | 榜单 / 歌单 ID；`Top` 不传时从 `randomMusic.txt` 池里随机取一个榜单 |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=random                            # 池内榜单随机一首
http://127.0.0.1:8080/api/music/qq?select=random&mode=Share&id=5386089080   # 指定歌单随机一首
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "mode": "Top",
    "id": 27,
    "title": "新歌榜",
    "total": 100,
    "listen": 150138,
    "intro": "1.榜单定义：QQ音乐站内播放热度排名前100首新歌，<br>2.更新频率：分为实时榜和日榜，实时榜每小时更新，日榜每天更新。 <br>3.排序依据：<br>按照播放热度排序，……",
    "cover": "http://y.gtimg.cn/music/photo_new/T003R500x500M000003wP2kg3UfI32.jpg",
    "data": {
        "num": 84,
        "title": "绝色",
        "song": "绝色",
        "singer": "张靓颖",
        "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000003KezvE0WbI6o.jpg",
        "mid": "001YkCzW415gAI",
        "mv_vid": "004NZTzz015Mm1",
        "media_mid": "001YkCzW415gAI",
        "album_mid": "003KezvE0WbI6o",
        "link": "https://i2.y.qq.com/n3/other/pages/playsong/index.html?songmid=001YkCzW415gAI",
        "album_name": "绝色"
    }
}
```

### 字段说明

- 外层 `mode` / `id` / `title` / `total` / `listen` / `intro` / `cover` 为歌单元信息，与 `playlist` 完全一致（见第十章）。
- `data` 为单首歌曲，字段与 `search` 的列表项一致。

### 注意事项

- `data.num` 是该歌在歌单里的原始序号，不是随机编号。
- 每次请求重新随机，适合「来一首」；连点可能重复，可换不同 `id` 打散。
- 拿到 `mid` 后点歌：`select=play&mid=<mid>&type=10`。

---

## 十、playlist 歌单解析

拉取榜单 / 自建歌单的歌曲列表（歌单元信息 + 歌曲数组）。`getUserPlayLists` 返回的歌单 `id` 可直接喂给本接口。

### 请求参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `mode` | 否 | `Top` | `Top` 官方榜单 / `Share` 自建歌单，不区分大小写 |
| `id` | `Top` 否 / `Share` 是 | — | 同 `random` |
| `num` | 否 | `0` | 返回歌曲数量，`0` = 全部 |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=playlist&mode=Top&id=27&num=2      # 新歌榜前 2 首
http://127.0.0.1:8080/api/music/qq?select=playlist&mode=Share&id=5386089080  # 「我喜欢」全部歌曲
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "mode": "Top",
    "id": 27,
    "title": "新歌榜",
    "total": 100,
    "listen": 150138,
    "intro": "1.榜单定义：QQ音乐站内播放热度排名前100首新歌，<br>2.更新频率：分为实时榜和日榜，实时榜每小时更新，日榜每天更新。 <br>3.排序依据：<br>按照播放热度排序，……",
    "cover": "http://y.gtimg.cn/music/photo_new/T003R500x500M000003wP2kg3UfI32.jpg",
    "data": [
        {
            "num": 1,
            "title": "大梦归",
            "song": "大梦归",
            "singer": "周深",
            "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000003ZuQ5z05yCAP.jpg",
            "mid": "000EPEhY2os1I0",
            "mv_vid": "0022i2FJ1bu2bc",
            "media_mid": "000EPEhY2os1I0",
            "album_mid": "003ZuQ5z05yCAP",
            "link": "https://i2.y.qq.com/n3/other/pages/playsong/index.html?songmid=000EPEhY2os1I0",
            "album_name": "兰香如故 影视剧原声带"
        },
        {
            "num": 2,
            "title": "自由的你",
            "song": "自由的你",
            "singer": "G.E.M.邓紫棋",
            "cover": "https://y.gtimg.cn/music/photo_new/T002R500x500M000002Cy8kL400ft2.jpg",
            "mid": "002qUdaX4ba2ez",
            "mv_vid": "003qwPLG4bsiSr",
            "media_mid": "003qIE5u4Vk00t",
            "album_mid": "002Cy8kL400ft2",
            "link": "https://i2.y.qq.com/n3/other/pages/playsong/index.html?songmid=002qUdaX4ba2ez",
            "album_name": "自由的你"
        }
    ]
}
```

### 字段说明

- 外层歌单元信息同 `random`。
- `data` 为数组，按歌单原始顺序编号（`num` 从 1 起），单首字段与 `search` 列表项一致。

### 注意事项

- 拉取失败统一返回 `-1 获取歌单失败，请检查id是否错误`，先检查 `id` 与 `mode` 是否匹配。
- `Top` 的榜单 ID 池在 `randomMusic.txt`（每行一个 ID，兼容逗号分隔），可自行增删。

---

## 十一、getUserInfo 查用户主页资料

按数字 uin 查 QQ 音乐用户主页资料与音乐评价（个人简介）。

### 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `uin` | 是 | 用户数字 uin |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=getUserInfo&uin=2363768762
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "uin": "2363768762",
        "name": "辞轩词.",
        "avatar": "http://thirdqq.qlogo.cn/g?b=sdk&k=ymUXy9WUuxAiaSicIic1Ae8UA&kti=alnrdxHyHcE&s=640&t=1780828901",
        "avatar_modify_time": 1780828901,
        "fans_num": 0,
        "follow_num": 36,
        "visitor": 140,
        "background": "",
        "ip": "湖北",
        "gender": "女",
        "constellation": "双子座",
        "description": "你是占比10.16%的“ESFJ”人格伙伴们中的一个。……本周你与“周杰伦”的声音完美邂逅。"
    }
}
```

### 字段说明

| 字段 | 说明 |
| --- | --- |
| `uin` | 回显入参 |
| `name` | 昵称 |
| `avatar` | 头像（已放大到 640） |
| `avatar_modify_time` | 头像更新时间戳（取自头像 URL 的 `t=`） |
| `fans_num` / `follow_num` / `visitor` | 粉丝 / 关注 / 访客数 |
| `background` | 主页背景图，无则空串 |
| `ip` | 主页展示的 IP 属地 |
| `gender` | 性别 |
| `constellation` | 星座 |
| `description` | 音乐评价（个人简介），取不到返回空串 |

### 注意事项

- `description` 由独立接口拼装，为空串不代表整体失败（`code` 仍为 `0`）。
- uin 不存在或主页接口异常时返回 `-4 未知错误`。

---

## 十二、getUserPlayLists 查用户收藏歌单列表

按数字 uin 查用户资料统计、听歌 / VIP 等级与歌单列表（「我喜欢」+ 收藏 / 创建的歌单）。两步通道：先按数字 uin 搜用户拿 `encrypt_uin`，再拉主页歌单分组。

### 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `uin` | 是 | 用户数字 uin |

### 请求示例

```
http://127.0.0.1:8080/api/music/qq?select=getUserPlayLists&uin=2363768762
```

### 成功返回

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "user": {
            "uin": "2363768762",
            "encrypt_uin": "owosoiSsNeSsoc**",
            "name": "辞轩词.",
            "avatar": "http://thirdqq.qlogo.cn/g?b=sdk&k=ymUXy9WUuxAiaSicIic1Ae8UA&kti=alnrdxHyHcE&s=640&t=1780828901",
            "fans_num": 0,
            "follow_num": 36,
            "visitor": 141,
            "friend_num": 0,
            "diss_num": 2,
            "is_self": 0,
            "is_follow": 0,
            "listen_level": 9,
            "nsvip_level": 0,
            "nsui_level": 0
        },
        "list": [
            {
                "num": 1,
                "id": "5386089080",
                "title": "喜欢",
                "cover": "http://y.gtimg.cn/music/photo_new/T002R500x500M000003cKIKZ1J4Yyu_1.jpg",
                "info": "111首歌曲    4张专辑    2张歌单",
                "song_num": 111
            },
            {
                "num": 2,
                "id": "9746103997",
                "title": "NEW 歌单",
                "cover": "",
                "info": "0首    0次播放    ",
                "song_num": 0
            },
            {
                "num": 3,
                "id": "9737281611",
                "title": "新建歌单1",
                "cover": "http://y.gtimg.cn/music/photo_new/T002R500x500M000000f01724fd7TH.jpg?n=1",
                "info": "1首    2次播放    ",
                "song_num": 1
            }
        ],
        "total": 3,
        "video_num": 0,
        "article_num": 0,
        "radio_num": 0
    }
}
```

### 字段说明

`user`：

| 字段 | 说明 |
| --- | --- |
| `uin` / `encrypt_uin` | 入参 uin / 上游加密 uin |
| `name` / `avatar` | 昵称 / 头像（已放大到 640） |
| `fans_num` / `follow_num` / `visitor` / `friend_num` | 粉丝 / 关注 / 访客 / 好友数 |
| `diss_num` | 歌单数 |
| `is_self` / `is_follow` | 是否本人 / 是否已关注（`1` = 是） |
| `listen_level` | 听歌等级 |
| `nsvip_level` / `nsui_level` | 会员等级（绿钻 / 音乐包等，无则 0） |

`list[]`：

| 字段 | 说明 |
| --- | --- |
| `num` | 序号（本接口生成，「我喜欢」排最前） |
| `id` | 歌单 ID（dissid 字符串），可直接喂 `select=playlist&mode=Share&id=<id>` |
| `title` / `cover` | 歌单名 / 封面（已放大到 500x500，可能为空串） |
| `info` | 上游副标题原文 |
| `song_num` | 歌曲数（「我喜欢」取上游数值，其余从 `info` 的「N首」解析） |

`data` 其余：`total` 歌单总数、`video_num` / `article_num` / `radio_num` 视频 / 专栏 / 播客数量。

### 注意事项

- `list[0]` 通常是「我喜欢」，其 `id` 可直接 `select=playlist&mode=Share&id=<id>` 解析出全部歌曲。
- 主页对陌生人不可见（隐私）时会自动换 ck 池内其余 Cookie 重试；全部不可见则返回 `-5 Ta还没有收藏歌单，或主页开启了隐私对陌生人不可见`。
- 搜不到该 uin 返回 `-3 获取失败，没有获取到对应的QQ音乐用户`。

---

## 十三、典型调用链路

### 场景 1：关键词点歌（最常见）

1. `select=search&msg=晴天` → 拿到 `data[0].mid`
2. `select=play&mid=<mid>&type=10` → 拿到 `data.music` 播放

或一步到位：

```
select=play&msg=晴天&n=1&type=10
```

### 场景 2：先查可用音质再点歌

1. `select=quality&mid=<mid>` → 看 `qualities` 里哪些 `available=true`
2. 挑一个 `type`（例如想省流量选 `7` M4A 96k，要音质选 `12` 无损，要臻品母带选 `14`）
3. `select=play&mid=<mid>&type=<type>`

### 场景 3：播放页（音频 + 歌词 + 评论 + MV）

```
select=play&mid=<mid>            播放直链
select=lyric&mid=<mid>           歌词
select=comment&mid=<mid>&num=20  评论
select=mv&mid=<mid>              MV
```

### 场景 4：搜索框联想

```
输入时：select=keyword&msg=<正在输入的内容>
回车后：select=search&msg=<完整关键词>
```

### 场景 5：随机点歌

```
select=random                      池内榜单随机一首（或 mode=Share&id=<歌单id>）
拿到 data.mid 后：select=play&mid=<mid>&type=10
```

### 场景 6：看别人的主页与歌单并点歌

```
select=getUserInfo&uin=<uin>                 主页资料 + 音乐评价
select=getUserPlayLists&uin=<uin>            歌单列表，取 list[].id
select=playlist&mode=Share&id=<歌单id>       歌曲列表，取 data[].mid
select=play&mid=<mid>&type=10                点歌
```

---

## 十四、酷我音乐（/api/music/kw）

接口入口：`/api/music/kw`

- 测试地址：`http://127.0.0.1:8080/api/music/kw`
- 支持的 `select`：`search`、`play`、`lyric`、`quality`、`mv`
- 不支持：`comment`、`keyword`

### 通用参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | 接口类型 |
| `echo` | 否 | `json` | `text` 仅 `search`、`lyric` 支持 |
| `id` | 视接口 | — | **歌曲 id**（对应 QQ 的 `mid`） |

酷我不需要 Cookie，`Cookie` 参数传了也会用，但不是必须的。

### 14.1 search 搜索歌曲列表

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `num` | 否 | `20` | 每页数量，**无上限**（实测 `num=100` 正常返回 100 条） |
| `page` | 否 | `1` | 页码，从 1 开始（内部转为酷我的 `pn`，`pn = page - 1`） |

```
http://127.0.0.1:8080/api/music/kw?select=search&msg=晴天&num=2
```

返回结构与 QQ 完全一致，仅 `mid` 换成 `id`：

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "title": "晴天",
            "song": "晴天",
            "singer": "周杰伦",
            "cover": "https://img2.kuwo.cn/star/albumcover/500/...jpg",
            "id": "228908",
            "mv_vid": "8132306",
            "media_mid": "",
            "album_mid": "",
            "link": "https://www.kuwo.cn/play_detail/228908",
            "album_name": "叶惠美"
        }
    ]
}
```

> `media_mid`、`album_mid` 酷我没有对应字段，固定为空字符串。

### 14.2 play 点歌

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | 二选一 | — | 歌曲 id |
| `msg` | 二选一 | — | 搜索关键词，配合 `n` 使用 |
| `n` | 二选一 | `0` | 序号，从 1 开始 |
| `type` | 否 | `2000kflac` | 音质（酷我 br 字符串），见下方表；非法值回落到默认 |
| `filename` | 否 | — | **忽略**（酷我按 `id` + 音质取地址，不用 filename 拼接） |
| `adaptive` | 否 | — | 传 `1` 时，获取失败自动降级为 `type=128kmp3` 重试一次 |

#### 音质表（type）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `100kogg` | OGG | 96k | |
| `192kogg` | OGG | 192k | |
| `300kogg` | OGG | 320k | |
| `48kaac` | M4A | 48k | 酷我只有 48k 一档 AAC |
| `128kmp3` | MP3 | 128k | `adaptive` 降级目标 |
| `320kmp3` | MP3 | 320k | |
| `2000kflac` | FLAC | 无损 | **默认** |
| `20900kmflac` | FLAC | 臻品母带 | 加密文件，响应含 `ekey`；部分歌曲无此档 |
| `20201kmflac` | FLAC | 臻品全景声 2.0 | 加密文件，响应含 `ekey` |
| `20501kmflac` | FLAC | 臻品全景声 5.1 | 加密文件，响应含 `ekey` |
| `24000kmgg` | MGG | 臻品全景声 7.1.4 | 加密文件，响应含 `ekey` |
| `25000kmmp4` | MMP4 | DTS:X 全景声 | 加密文件，响应含 `ekey` |

```
http://127.0.0.1:8080/api/music/kw?select=play&id=228908&type=2000kflac
http://127.0.0.1:8080/api/music/kw?select=play&msg=晴天&n=1&type=320kmp3
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "2000kflac",
    "data": {
        "num": 1,
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://img2.kuwo.cn/star/albumcover/500/...jpg",
        "id": "228908",
        "mv_vid": "",
        "media_mid": "",
        "album_mid": "",
        "album_name": "叶惠美",
        "music": "http://xxx.kuwo.cn/...（带签名的直链，参数含时效）",
        "link": "https://www.kuwo.cn/play_detail/228908"
    }
}
```

**注意事项**

- 返回字段与 QQ 音源**逐字段对齐**，仅主键由 `mid` 换成 `id`。
- `mv_vid` 恒为空：新的 `musicpay` 详情接口不返回 MV vid，需要时用 `select=mv&id=` 单独取。
- **档位回落的坑**：请求某档但酷我没有该文件时，接口**不会报错**，而是返回一个较低档位的地址。代码里已校验返回的 `bitrate`/`format` 是否与请求的 `br` 一致，不一致按获取失败处理（返回 `-6`），所以不会拿到错误音质的文件。
- **加密档位**：`20900kmflac` / `20201kmflac` / `20501kmflac` / `24000kmgg` / `25000kmmp4` 上游返回的是 `.mflac` / `.mgg` / `.mmp4` **加密文件**，响应里会带 `ekey` 字段，客户端需用它解密；本接口只透传签名直链与 ekey，不做解密。
- `2000kflac` / `4000kflac` 返回 `flac`；加密档分别返回 `mflac` / `mgg` / `mmp4`。
- 直链参数里的 `$` 会被替换为 `=`（酷我签名地址的固定格式）。
- 传 `id` 和 `msg+n` 同时存在时，**优先走 `msg+n`**（与 QQ 一致）。

### 14.3 lyric 歌词

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |
| `echo` | 否 | `text` 时直接输出 LRC 文本 |

```
http://127.0.0.1:8080/api/music/kw?select=lyric&id=228908
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "228908",
        "lyric": "[ti:晴天]\n[ar:周杰伦]\n..."
    }
}
```

**注意事项**

- 酷我歌词接口**不稳定**：上游是多节点负载均衡，约一半节点会随机返回 `301 音乐查询失败`。代码内已做 **5 次重试**（实测 5 次内必成功），调用方无需处理。
- 请求必须带 `Referer`，代码内已处理。

### 14.4 quality 查看音质

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |

```
http://127.0.0.1:8080/api/music/kw?select=quality&id=468346562
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": "月亮照山川",
        "title": "月亮照山川",
        "singer": "窝窝",
        "cover": "http://img2.kuwo.cn/star/albumcover/120/s4s34/20/2979959687.jpg",
        "id": "468346562",
        "media_mid": "",
        "mv_vid": "",
        "album_mid": "66960321",
        "album_name": "月亮照山川",
        "qualities": [
            { "type": "100kogg",     "name": "OGG 96k",     "br": "100kogg",     "ext": "ogg",   "size": 2694840,  "available": true },
            { "type": "192kogg",     "name": "OGG 192k",    "br": "192kogg",     "ext": "ogg",   "size": 5337252,  "available": true },
            { "type": "300kogg",     "name": "OGG 320k",    "br": "300kogg",     "ext": "ogg",   "size": 0,        "available": false },
            { "type": "48kaac",      "name": "M4A 48k",     "br": "48kaac",      "ext": "m4a",   "size": 1394606,  "available": true },
            { "type": "128kmp3",     "name": "MP3 128k",    "br": "128kmp3",     "ext": "mp3",   "size": 3649044,  "available": true },
            { "type": "320kmp3",     "name": "MP3 320k",    "br": "320kmp3",     "ext": "mp3",   "size": 9122611,  "available": true },
            { "type": "2000kflac",   "name": "无损 FLAC",   "br": "2000kflac",   "ext": "flac",  "size": 31729848, "available": true },
            { "type": "4000kflac",   "name": "母带 FLAC",   "br": "4000kflac",   "ext": "flac",  "size": 0,        "available": false },
            { "type": "20900kmflac", "name": "臻品母带",     "br": "20900kmflac", "ext": "mflac", "size": 174981939,"available": true }
        ]
    }
}
```

> **`size` 来自桌面端 `musicpay.kuwo.cn/music.pay` 详情接口的 `MINFO` / `N_MINFO`**（形如 `level:ff,bitrate:2000,format:flac,size:30.26Mb`），按 `Mb` 换算成字节，为**约数**（上游只给两位小数）。
> `available` 即 `size > 0`；加密档（mflac/mgg/mmp4）在上游有文件时同样标 `true`，需配合响应里的 `ekey` 解密。
> 字段与 QQ 的 `quality` 对齐：`data` 仅主键由 `mid` 换成 `id`；`qualities` 里用 `br`（酷我档位标识，与 `type` 相同）替代 QQ 的 `prefix`，其余 `type` / `name` / `ext` / `size` / `available` 一致。

### 14.5 mv 获取 MV 信息

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 二选一 | 歌曲 id，内部解析出 vid |
| `vid` | 二选一 | MV vid，可直接用 `search` 返回的 `mv_vid` |

```
http://127.0.0.1:8080/api/music/kw?select=mv&id=228908
```

```json
{
    "code": -7,
    "msg": "酷我MV直链暂不可用",
    "data": {
        "mv_vid": "8132306",
        "name": "晴天",
        "cover": "https://img2.kuwo.cn/star/albumcover/500/...jpg"
    }
}
```

**注意事项**

- 酷我 MV 播放直链接口目前受反爬限制（`CSRF Token` / `请求非法`），试过的公开接口全部拿不到直链，**本接口只返回元信息，恒返回 `-7`**。
- 拿不到 vid 时（该曲无 MV）`data` 为 `null`。

---

## 十五、网易云音乐（/api/music/wy）

接口入口：`/api/music/wy`

- 测试地址：`http://127.0.0.1:8080/api/music/wy`
- 支持的 `select`：`search`、`play`、`lyric`、`quality`
- 不支持：`comment`、`keyword`、`mv`

### 通用参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | 接口类型 |
| `echo` | 否 | `json` | `text` 仅 `search`、`lyric` 支持 |
| `id` | 视接口 | — | **歌曲 id**（对应 QQ 的 `mid`） |
| `cookie` | 否 | — | 指定本次请求使用的酷狗 Cookie（整串 `kg_mid/kg_dfid/kg_token/kg_userid`，也可直接传抓包链接）；只用于本次请求、不落库；不传则从后台「音乐 CK 号池」**随机**取一条 |

> **Cookie 决定音质上限**：网易云高音质直链需要登录态（且需对应会员等级），未登录只能拿到 128k。号池在管理后台「音乐 CK」中维护，每个平台一条完整 Cookie 串（不是 key=value 片段，是整串）。

### 15.1 search 搜索歌曲列表

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `num` | 否 | `20` | 每页数量 |
| `page` | 否 | `1` | 页码，从 1 开始（内部转为 `offset`，`offset = (page - 1) * num`） |

```
http://127.0.0.1:8080/api/music/wy?select=search&msg=海阔天空&num=2
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "title": "海阔天空",
            "song": "海阔天空",
            "singer": "BEYOND",
            "cover": "http://p1.music.126.net/...jpg",
            "id": "347230",
            "mv_vid": "",
            "media_mid": "",
            "album_mid": "25871",
            "link": "https://music.163.com/#/song?id=347230",
            "album_name": "乐与怒"
        }
    ]
}
```

> `mv_vid` 取自网易云的 `mv` 字段，**无 MV 时为空字符串**（网易云用 `0` 表示无 MV）。`media_mid` 网易云没有对应字段，固定为空。

### 15.2 play 点歌

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | 二选一 | — | 歌曲 id |
| `msg` | 二选一 | — | 搜索关键词，配合 `n` 使用 |
| `n` | 二选一 | `0` | 序号，从 1 开始 |
| `type` | 否 | `exhigh` | 音质（网易云 level 字符串），见下方表；非法值回落到默认 |
| `filename` | 否 | — | **忽略**（网易云按 `id` + 音质取地址） |
| `adaptive` | 否 | — | 传 `1` 时，获取失败自动降级为 `type=standard` 重试一次 |

#### 音质表（type）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `standard` | MP3 | 128k | `adaptive` 降级目标 |
| `higher` | MP3 | 192k | |
| `exhigh` | MP3 | 320k | **默认** |
| `lossless` | FLAC | 无损 | |
| `hires` | FLAC | Hi-Res | |
| `jyeffect` | FLAC | 高清环绕声 | |
| `sky` | FLAC | 沉浸环绕声 | 多数曲目回落 `jyeffect` |
| `vivid` | AV3A | Audio Vivid 臻音全景声 | |
| `dolby` | FLAC | 杜比全景声 | 实测回落 `vivid` |
| `jymaster` | FLAC | 超清母带 | |

```
http://127.0.0.1:8080/api/music/wy?select=play&id=347230&type=lossless
http://127.0.0.1:8080/api/music/wy?select=play&msg=海阔天空&n=1&type=exhigh
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "lossless",
    "data": {
        "num": 1,
        "song": "海阔天空",
        "title": "海阔天空",
        "singer": "BEYOND",
        "cover": "http://p1.music.126.net/...jpg",
        "id": "347230",
        "mv_vid": "",
        "media_mid": "",
        "album_mid": "25871",
        "album_name": "乐与怒",
        "music": "http://m704.music.126.net/20231011.../xxx.flac?authSecret=...",
        "link": "https://music.163.com/#/song?id=347230"
    }
}
```

**注意事项**

- **高音质会自动回落，响应 `type` 回显真实档位**：歌曲没有 Hi-Res、母带等档位时，网易云**不报错**，而是返回较低档位的地址（例如请求 `hires` 实际拿到无损）。接口会读取上游 `data.level`，把响应里的 `type` 改成真实档位（如上例返回 `"type": "lossless"`），不会把无损标成 Hi-Res。
- **无版权 / 需付费**时 `url` 为 `null`、上游 `code` 为 `404`，本接口按获取失败处理，返回 `-6`。
- 直链接口**必须带 `encodeType` 参数**（缺了会返回空响应，不是报错），代码内已按档位自动带上 `mp3` 或 `flac`。
- 直链带时效，拿到后应尽快使用。

### 15.3 lyric 歌词

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |
| `echo` | 否 | `text` 时直接输出 LRC 文本 |

```
http://127.0.0.1:8080/api/music/wy?select=lyric&id=347230
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "347230",
        "lyric": "[00:00.00] 作词 : 黄家驹\n..."
    }
}
```

**注意事项**

- 只返回**原文歌词**，没有翻译（`tlyric`）和音译（`romalrc`）。
- 网易云的歌词前面常有 `[by:...]` 等标签，格式与 QQ 略有差异，都是标准 LRC。

### 15.4 quality 查看音质

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |

```
http://127.0.0.1:8080/api/music/wy?select=quality&id=347230
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": "海阔天空",
        "title": "海阔天空",
        "singer": "BEYOND",
        "cover": "http://p1.music.126.net/...jpg",
        "id": "347230",
        "media_mid": "",
        "mv_vid": "",
        "album_mid": "25871",
        "album_name": "乐与怒",
        "qualities": [
            { "type": "standard", "name": "MP3 128k",     "ext": "mp3",  "br": 128001, "size": 5217010,  "available": true },
            { "type": "higher",   "name": "MP3 192k",     "ext": "mp3",  "br": 192001, "size": 7825493,  "available": true },
            { "type": "exhigh",   "name": "MP3 320k",     "ext": "mp3",  "br": 320001, "size": 13042460, "available": true },
            { "type": "lossless", "name": "无损 FLAC",    "ext": "flac", "br": 797831, "size": 32511640, "available": true },
            { "type": "hires",    "name": "Hi-Res",       "ext": "flac", "br": 797831, "size": 32511640, "available": true },
            { "type": "jyeffect", "name": "高清环绕声",    "ext": "flac", "br": 797831, "size": 32511640, "available": true },
            { "type": "dolby",    "name": "杜比全景声",    "ext": "flac", "br": 797831, "size": 32511640, "available": true },
            { "type": "jymaster", "name": "超清母带",      "ext": "flac", "br": 797831, "size": 32511640, "available": true }
        ]
    }
}
```

**注意事项**

- `size`、`br` 取自上游返回，**实测与真实文件一致**。
- 该接口会**逐档请求一次**（8 档 = 8 次），比较慢。
- 由于存在回落，**同一首歌多个档位可能返回完全相同的 `size` 和 `br`**（上例中无损以下的 5 档文件完全相同，说明该曲最高只有基础无损）。**看 `size` 是否重复就能判断真实有几个档位。**

---

## 十六、咪咕音乐（/api/music/mg）

接口入口：`/api/music/mg`

- 测试地址：`http://127.0.0.1:8080/api/music/mg`
- 支持的 `select`：`search`、`play`、`lyric`、`quality`
- 不支持：`comment`、`keyword`、`mv`

### 通用参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | 接口类型 |
| `echo` | 否 | `json` | `text` 仅 `search`、`lyric` 支持 |
| `id` | 视接口 | — | **歌曲 id**（对应 QQ 的 `mid`） |

咪咕不需要 Cookie。

### 16.1 search 搜索歌曲列表

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `num` | 否 | `20` | 每页数量 |
| `page` | 否 | `1` | 页码，从 1 开始（内部转为 `pageNo`） |

```
http://127.0.0.1:8080/api/music/mg?select=search&msg=晴天&num=2
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "title": "晴天",
            "song": "晴天",
            "singer": "周杰伦",
            "cover": "https://d.musicapp.migu.cn/...jpg",
            "id": "3790007",
            "mv_vid": "",
            "media_mid": "",
            "album_mid": "1105188895",
            "link": "https://music.migu.cn/v3/music/song/3790007",
            "album_name": "叶惠美"
        }
    ]
}
```

> 搜索结果里没有 MV 字段，`mv_vid` 固定为空；`media_mid` 也没有对应字段。

### 16.2 play 点歌

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | 二选一 | — | 歌曲 id |
| `msg` | 二选一 | — | 搜索关键词，配合 `n` 使用 |
| `n` | 二选一 | `0` | 序号，从 1 开始 |
| `type` | 否 | `320k` | 音质名，见下方表；非法值回落到默认 |
| `filename` | 否 | — | **忽略**（咪咕按 `id` + 音质构造地址） |
| `adaptive` | 否 | — | 传 `1` 时，获取失败自动降级为 `type=128k` 重试一次 |

#### 音质表（type）

| type | 格式 | 码率 | 实测文件大小（《晴天》id=3790007） |
| --- | --- | --- | --- |
| `128k` | MP3 | 128k | 4,317,311 |
| `320k` | MP3 | 320k | 10,792,962 |
| `flac` | FLAC | 无损 | 31,529,675 |
| `flac24bit` | FLAC | Hi-Res | 该曲无此档 |
| `hires` | FLAC | Hi-Res | 同 `flac24bit` |
| `atmos` | WAV | 全景声 | 71,380,604 |
| `master` | WAV | 母带 | 该曲无此档 |

```
http://127.0.0.1:8080/api/music/mg?select=play&id=3790007&type=flac
http://127.0.0.1:8080/api/music/mg?select=play&msg=晴天&n=1&type=320k
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "flac",
    "data": {
        "num": 1,
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://d.musicapp.migu.cn/...jpg",
        "id": "3790007",
        "mv_vid": "",
        "media_mid": "",
        "album_mid": "1105188895",
        "album_name": "叶惠美",
        "music": "https://freetyst.nf.migu.cn/public/.../%E6%AD%8C%E6%9B%B2%E4%B8%8B%E8%BD%BD/flac/....flac",
        "link": "https://music.migu.cn/v3/music/song/3790007"
    }
}
```

#### 高音质是怎么来的（重要）

咪咕的播放接口**只返回 128k MP3 的直链**，高音质靠**替换地址中的音质片段**实现：

- 原地址形如 `.../标清高清/MP3_128_16_Stero/xxx.mp3`
- 把 `标清高清/MP3_128_16_Stero` 换成目标片段、把 `.mp3` 换成对应扩展名即可

| type | 地址中替换为 | 扩展名 |
| --- | --- | --- |
| `128k` | `标清高清/MP3_128_16_Stero` | `.mp3` |
| `320k` | `标清高清/MP3_320_16_Stero` | `.mp3` |
| `flac` | `歌曲下载/flac` | `.flac` |
| `flac24bit` / `hires` | `歌曲下载/flac_24bit` | `.flac` |
| `atmos` | `歌曲下载/wav_3d` | `.wav` |
| `master` | `歌曲下载/wav_32bit` | `.wav` |

**注意事项**

- 替换后的地址会**去掉原地址的签名 query**（实测不带 query 也能正常访问），中文路径部分重新做了 URL 编码。
- 部分歌曲没有高音质文件，替换后是 **404**。代码内会对构造出的地址做一次 HEAD 校验，404 按获取失败返回 `-6`。
- **`master`（`歌曲下载/wav_32bit`）实测在多种歌曲上全部 404**，咪咕应该已下线该资源；`flac24bit`、`atmos` 则在不少歌曲上可用。
- 直链是静态 CDN 地址，不像 QQ/网易云那样带时效签名。

### 16.3 lyric 歌词

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |
| `echo` | 否 | `text` 时直接输出 LRC 文本 |

```
http://127.0.0.1:8080/api/music/mg?select=lyric&id=3790007
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "3790007",
        "lyric": "[00:00.00]晴天\n[00:01.00]词：周杰伦\n..."
    }
}
```

**注意事项**

- 歌词地址随**播放接口**一起返回（`data.lrcUrl`），所以取歌词会比其它平台多一次上游请求。
- 咪咕旧的 h5 歌词接口（`m.music.migu.cn/migumusic/h5/song/lyric`）已改为返回 HTML 页面，**已失效**，代码用的是新方式。

### 16.4 quality 查看音质

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `id` | 是 | 歌曲 id |

```
http://127.0.0.1:8080/api/music/mg?select=quality&id=3790007
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://d.musicapp.migu.cn/...jpg",
        "id": "3790007",
        "media_mid": "",
        "mv_vid": "",
        "album_mid": "1105188895",
        "album_name": "叶惠美",
        "qualities": [
            { "type": "128k",      "name": "MP3 128k",   "ext": "mp3",  "size": 4317311,  "available": true },
            { "type": "320k",      "name": "MP3 320k",   "ext": "mp3",  "size": 10792962, "available": true },
            { "type": "flac",      "name": "无损 FLAC",   "ext": "flac", "size": 31529675, "available": true },
            { "type": "flac24bit", "name": "Hi-Res FLAC", "ext": "flac", "size": 0,        "available": false },
            { "type": "hires",     "name": "Hi-Res FLAC", "ext": "flac", "size": 0,        "available": false },
            { "type": "atmos",     "name": "全景声 WAV",   "ext": "wav",  "size": 71380604, "available": true },
            { "type": "master",    "name": "母带 WAV",     "ext": "wav",  "size": 0,        "available": false }
        ]
    }
}
```

**注意事项**

- `size` 由**逐档 HEAD 探测**得到，是真实文件字节数。
- 该接口会逐档发一次 HEAD（7 档 = 7 次），比较慢。

---

## 十七、酷狗音乐（/api/music/kg）

接口入口：`/api/music/kg`

- 测试地址：`http://127.0.0.1:8080/api/music/kg`
- 支持的 `select`：`search`、`play`（`music` 为别名）、`lyric`、`quality`、`random`、`rank`、`mv`、`comment`
- 不支持：`playlist`、`keyword`、`getUserInfo`、`getUserPlayLists`
- 定位主键用 **`hash`**（酷狗没有独立数字 id）；`select` 缺省但带 `hash` 时自动按 `play` 处理，`music` 是 `play` 的旧别名
- 酷狗使用内置凭证，**不需要 Cookie**

### 通用参数

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search`（带 `hash` 时为 `play`） | 接口类型 |
| `echo` | 否 | `json` | `text` 仅 `search`、`lyric`、`random`、`rank`、`comment` 支持 |
| `hash` | 视接口 | — | 歌曲 hash（对应 QQ 的 `mid`、其他平台的 `id`） |

### 17.1 search 搜索歌曲列表

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `num` | 否 | `20` | 每页数量 |
| `page` | 否 | `1` | 页码，从 1 开始 |

```
http://127.0.0.1:8080/api/music/kg?select=search&msg=周杰伦&num=3
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "song": "晴天",
            "singer": "周杰伦",
            "cover": "http://imge.kugou.com/stdmusic/20230920/...jpg",
            "hash": "b3a52a7a958bf0aed0ebfba2e9a818b7",
            "album_audio_id": 32100650,
            "album_id": "966846",
            "album_name": "叶惠美"
        }
    ]
}
```

**text 模式**（`echo=text`）：

```
http://127.0.0.1:8080/api/music/kg?select=search&msg=周杰伦&num=3&echo=text
```

```
1、晴天——周杰伦·叶惠美
2、夜曲——周杰伦·十一月的萧邦
3、稻香——周杰伦·魔杰座
```

### 17.2 play 点歌

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `hash` | 二选一 | — | 歌曲 hash |
| `msg` + `n` | 二选一 | — | 搜索关键词 + 序号（1 起），取搜索结果第 `n` 首 |
| `type` | 否 | `128` | 音质（酷狗原生档位），见下方表 |
| `mode` | 否 | `1` | `1` 返回 JSON / `2` 302 跳转备份直链 / `3` 仅歌曲信息（不含直链） |

#### 音质表（type）

| type | 格式 | 码率 | 备注 |
| --- | --- | --- | --- |
| `128` | MP3 | 128k | **默认** |
| `320` | MP3 | 320k | |
| `flac` | FLAC | 无损 | |
| `hires` | FLAC | Hi-Res | 原生档位 `high` |
| `super` | DFF | DSD 母带 | 原生档位 `super`，需超级 VIP |
| `dolby_768` | MP4 | 杜比全景声 768k | 原生档位 `dolby_768` |
| `dolby_640` | MP4 | 杜比全景声 640k | 原生档位 `dolby_640` |
| `dolby_448` | MP4 | 杜比全景声 448k | 原生档位 `dolby_448` |
| `viper_tape` | FLAC | 蝰蛇母带 | 需**标准版（appid=1005）超级 VIP**，仅部分歌曲有 |
| `viper_clear` | FLAC | 蝰蛇超清 | 需标准版超级 VIP |
| `viper_hifi` | FLAC | 蝰蛇Hifi | 需标准版超级 VIP |
| `viper_atmos` | FLAC | 蝰蛇全景声 | 需标准版超级 VIP，返回 FLAC |
| `dolby` | 多声道 | 杜比全景声 | 原生档位 `dolby`（eac3/mp4），需超级 VIP |

```
http://127.0.0.1:8080/api/music/kg?select=play&hash=b3a52a7a958bf0aed0ebfba2e9a818b7&type=flac
http://127.0.0.1:8080/api/music/kg?select=play&msg=周杰伦&n=1&type=320
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "flac",
    "data": {
        "num": 1,
        "song": "晴天",
        "singer": "周杰伦",
        "cover": "http://imge.kugou.com/stdmusic/20230920/...jpg",
        "hash": "b3a52a7a958bf0aed0ebfba2e9a818b7",
        "album_audio_id": 32100650,
        "album_id": "966846",
        "album_name": "叶惠美",
        "link": "https://h5.kugou.com/v2/v-5a15aeb1/index.html?hash=b3a52a7a958bf0aed0ebfba2e9a818b7&album_audio_id=32100650",
        "music": "http://fsandroidelder.tx.kugou.com/.../xxx.flac（带签名的直链，参数含时效）",
        "lyric": "[ti:晴天]\n[ar:周杰伦]\n..."
    }
}
```

**注意事项**

- **同歌不同档位是不同的 hash**：接口会先查该歌全部档位（`get_res_privilege`），目标档可用就换用该档 hash，不可用则**自动降级为可用的最高档**（不报错）。
- 顶层 `type` **回显实际命中的档位**（降级后可能与请求值不同），以它为准。
- `mode=3` 时不请求直链，`type` 回显请求值；`mode=2` 直接 302 到备份直链（cmd=101 通道）。
- 传 `hash` 和 `msg+n` 同时存在时，**优先走 `hash`**。

### 17.3 lyric 歌词

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `hash` | 是 | 歌曲 hash |
| `echo` | 否 | `text` 时直接输出 LRC 文本 |

```
http://127.0.0.1:8080/api/music/kg?select=lyric&hash=b3a52a7a958bf0aed0ebfba2e9a818b7
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "hash": "b3a52a7a958bf0aed0ebfba2e9a818b7",
        "lyric": "[ti:晴天]\n[ar:周杰伦]\n..."
    }
}
```

### 17.4 quality 查看音质

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `hash` | 是 | 歌曲 hash |

```
http://127.0.0.1:8080/api/music/kg?select=quality&hash=b3a52a7a958bf0aed0ebfba2e9a818b7
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "song": "晴天",
        "singer": "周杰伦",
        "cover": "http://imge.kugou.com/stdmusic/20230920/...jpg",
        "hash": "b3a52a7a958bf0aed0ebfba2e9a818b7",
        "album_audio_id": 32100650,
        "album_name": "叶惠美",
        "qualities": [
            { "type": "128",  "name": "MP3 128k",     "br": 128,  "ext": "mp3",  "size": 3773119,  "available": true },
            { "type": "320",  "name": "MP3 320k",     "br": 320,  "ext": "mp3",  "size": 9432496,  "available": true },
            { "type": "flac", "name": "无损 FLAC",     "br": 937,  "ext": "flac", "size": 20413412, "available": true },
            { "type": "hires", "name": "Hi-Res FLAC",  "br": 1642, "ext": "flac", "size": 44015025, "available": true }
        ]
    }
}
```

**注意事项**

- `size` 是真实文件字节数，`br` 单位为 kbps，一次请求即可拿到全部档位（无需逐档探测）。
- 歌曲无版权、详情取不到时返回 `-7 获取失败，可能存在版权问题`。

### 17.5 random 随机推荐歌曲

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `num` | 否 | `6` | 返回数量，取值 `1`~`50`，超出范围按 `6` 处理 |
| `echo` | 否 | `json` | `text` 时返回纯文本列表 |

```
http://127.0.0.1:8080/api/music/kg?select=random&num=3
```

返回结构与 `search` 一致（`code` / `msg` / `data`），`data` 为随机推荐歌曲列表。

- 推荐接口失败或无数据时返回 `-2 推荐获取失败或无结果`。

### 17.6 rank 榜单歌曲

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `rank_id` | 否 | `1` | 榜单 id，<1 按 `1` 处理 |
| `page` | 否 | `1` | 页码，从 1 开始 |
| `num` | 否 | `100` | 返回数量，上限 `100`；服务端单页上限 50，超过自动分页聚合 |
| `echo` | 否 | `json` | `text` 时返回纯文本列表 |

```
http://127.0.0.1:8080/api/music/kg?select=rank&rank_id=1&page=1&num=50
```

返回 `code` / `msg` / `total` / `data`，字段与 `search` 列表一致。

### 17.7 mv MV 获取

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `hash` | 否 | — | MV hash，传了直接返回该 MV 的详情与各清晰度直链 |
| `msg` | 否 | — | 不传 `hash` 时按关键字搜索 MV（`hash`、`msg` 至少传一个） |
| `n` | 否 | `0` | 配合 `msg` 使用：`0` 返回搜索列表，`>0` 返回该序号的 MV 详情 |
| `page` | 否 | `1` | MV 搜索页码 |
| `num` | 否 | `20` | MV 搜索数量 |

```
http://127.0.0.1:8080/api/music/kg?select=mv&hash=9d0e5f8c0a4f4c7f9c1f4c2a6c8d0e1f
http://127.0.0.1:8080/api/music/kg?select=mv&msg=晴天&n=1
```

- 搜索列表项字段：`num`、`song`、`singer`、`cover`、`hash`、`album_id`、`album_name`、`thumb_mp4`、`duration`。
- 详情 `data` 含 `hash`、`song`、`singer`、`cover`、`thumb_mp4` 与 `list`（各清晰度直链，字段 `index`、`type`、`name`、`ext`、`size`、`url`）。
- `hash`、`msg` 都未传返回 `-2 请输入msg或hash参数`；`n` 越界返回 `-4 序号错误`；hash 查不到返回 `-2 获取失败，检查hash是否正确，或者MV是否存在`；有 MV 但无可用清晰度返回 `-7 获取失败，该MV没有可用清晰度`。

### 17.8 comment 热门评论

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `album_audio_id` | 否 | — | 歌曲 album_audio_id，首选定位方式 |
| `hash` | 否 | — | 不传 `album_audio_id` 时用 hash 反查 album_audio_id |
| `code` | 否 | 歌曲评论默认 code | 评论类型 code，缺省使用内置的歌曲评论 code |
| `page` | 否 | `1` | 页码，从 1 开始 |
| `num` | 否 | `20` | 每页数量，上限 `50` |
| `echo` | 否 | `json` | `text` 时返回纯文本列表 |

```
http://127.0.0.1:8080/api/music/kg?select=comment&hash=b3a52a7a958bf0aed0ebfba2e9a818b7&num=20&page=1
```

返回 `code` / `msg` / `data`，`data` 含 `hash`、`total`、`list`；单条评论字段与 QQ 音乐评论接口一致：`num`、`avatar`、`nick`、`content`、`praise_num`、`time`。

- 两种定位都没传时返回 `-2 请输入album_audio_id参数（或 hash）`；上游失败或无结果返回 `-2 评论获取失败或无结果`。

### 17.9 错误码

| code | msg | 场景 |
| --- | --- | --- |
| `-1` | 暂无歌词 | `lyric` 接口无歌词 |
| `-2` | 请输入msg参数 | `search` 缺 `msg` |
| `-2` | 搜索失败或无结果 | `search` / `play` 的 `msg+n` 上游无结果 |
| `-2` | 请输入hash参数 | `lyric` / `quality` 缺 `hash` |
| `-2` | 请输入hash参数（或 msg+n） | `play` 两种定位都没传 |
| `-2` | 推荐获取失败或无结果 | `random` 上游失败或无数据 |
| `-2` | 榜单获取失败或无结果 | `rank` 上游失败或无数据 |
| `-2` | 请输入msg或hash参数 | `mv` 两种定位都没传 |
| `-2` | 获取失败，检查hash是否正确，或者MV是否存在 | `mv` 按 hash 取不到 MV |
| `-2` | 请输入album_audio_id参数（或 hash） | `comment` 两种定位都没传 |
| `-2` | 评论获取失败或无结果 | `comment` 上游失败或无数据 |
| `-3` | 获取音乐信息失败 | `play` 的 playInfo 取不到该 hash |
| `-4` | 序号错误（需1-N） | `play` 的 `n` 超出搜索结果范围 |
| `-4` | 序号错误 | `mv` 的 `n` 超出 MV 搜索结果范围 |
| `-5` | select参数出错 | `select` 传了不支持的值 |
| `-6` | 音乐获取失败，可能是音质太高或不存在，切换其他音质后试试 | `play` 四层降级都取不到直链 |
| `-7` | 获取失败，可能存在版权问题 | `quality` 详情取不到 |
| `-7` | 获取失败，该MV没有可用清晰度 | `mv` 有 MV 但没有可用清晰度 |

---

## 十八、汽水音乐（/api/music/qs）

**缺省 `select` 为 `play`**（其余平台缺省为 `search`）。

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `play` | `play` / `feed` / `lyric` / `comment` / `search` / `quality`，大小写不敏感 |
| `id` | play / lyric / comment / quality 必填 | — | 歌曲 id（19 位数字），兼容 `track_id`；`feed` 无需传 |
| `msg` | search 必填 | — | 搜索关键词 |
| `page` | 否 | `1` | 仅 `search` 使用；免签搜索只返回首屏，`page>1` 直接返回 `-1` |
| `num` | 否 | `20` | `search` 条数，最大 50 |
| `quality` | 否 | `highest` | 仅 `play` / `feed`：`highest` / `hi_res` / `spatial` / `higher` / `medium` / `lossless`；目标档位不可用时按 `highest → hi_res → spatial → higher → medium → lossless` 顺序降级 |
| `echo` | 否 | — | `text` 时 `lyric` / `search` 输出纯文本 |
| `cookie` | 否 | — | 汽水 Cookie；优先级：参数 `cookie` > 号池 `ck`。传了就取整曲，都不传走免签试听 |

取源有**两条链路**：

| 链路 | 触发条件 | 结果 |
| --- | --- | --- |
| 官方整曲 | 传了 Cookie（参数或号池） | 走 `/luna/pc/track_v2`（网关内置签名服务），返回**整曲**；音源为 `cenc-aes-ctr` 加密流，`data.encrypt` 给出解密参数，**客户端必须解密后才能播放** |
| 免签试听 | 未传 Cookie，或官方接口失败 | 走 `/luna/h5/seo_track` + `url_player_info`，再回退分享页 SSR；付费歌曲只返回试听片段并标记 `type=-1` |

> 签名服务地址与令牌由网关统一配置（`QS_SIGNER_URL` / `QS_SIGNER_TOKEN`），调用方无需关心。官方接口超时或失败时会自动降级到免签链路，不会整体报错。

### 18.1 play 点歌

```
http://127.0.0.1:8080/api/music/qs?id=7255195662504740866
http://127.0.0.1:8080/api/music/qs?select=play&id=7255195662504740866&quality=lossless
```

**带 Cookie（整曲，音源加密）**

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "1",
    "data": {
        "num": 1,
        "song": "瞬",
        "title": "瞬",
        "singer": "郑润泽",
        "cover": "https://p3-luna.douyinpic.com/...jpg",
        "id": "7255195662504740866",
        "mv_vid": "v10ad6g50000cinq453c77uenonqnjl0",
        "media_id": "7255195662504740866",
        "album_id": "7255195662503987202",
        "album_name": "瞬",
        "music": "https://v95-se-zjwztc-luna.douyinvod.com/...?mime_type=audio_mp4&...",
        "link": "https://www.qishui.com/share/track?track_id=7255195662504740866",
        "quality": "highest",
        "size": 9267540,
        "duration": 284925,
        "encrypt": {
            "method": "cenc-aes-ctr",
            "kid": "64afa2166c39fc6a9c98b4ac004733ca",
            "spade_a": "o7wtxFWzLfRjuinHULscxUy5A/5NtBzKUrAozGOcHtFiqiqxsQ==",
            "key": "bbaaa0683fae4f7f80639f5cbd28d4be"
        }
    }
}
```

**未带 Cookie（免签试听）**

`data` 字段与上面完全一致，但没有 `quality` / `size` / `duration` / `encrypt` 四个字段，且付费歌曲 `type` 为 `"-1"`：

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "-1",
    "data": {
        "num": 1,
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "https://p3.douyinpic.com/...jpg",
        "id": "7268065202525964346",
        "mv_vid": "",
        "media_id": "7268065202525964346",
        "album_id": "7268065202525964330",
        "album_name": "叶惠美",
        "music": "https://...m4a?&API=your-domain.com",
        "link": "https://www.qishui.com/share/track?track_id=7268065202525964346"
    }
}
```

字段说明：

| 字段 | 说明 |
| --- | --- |
| `type` | 输出字段：`1` 整首、`-1` 试听片段，不接受入参指定 |
| `quality` | 实际命中的档位（可能因降级与请求值不同） |
| `size` | 音源文件字节数，可用于进度条与是否下载判断 |
| `duration` | 歌曲总时长（毫秒） |
| `encrypt.method` | 固定 `cenc-aes-ctr`，即 AES-128-CTR |
| `encrypt.kid` | 密钥标识（MP4 `tenc` 默认 KID），仅用于一致性校验 |
| `encrypt.spade_a` | 上游原始密钥串（base64），仅供排查，客户端不需要 |
| `encrypt.key` | **已还原的 AES-128 密钥**，32 位十六进制字符串（16 字节），直接用于解密 |

> `music` 直链带时效签名，有效期很短，**请勿长期缓存**，每次点歌重新请求获取。

#### 解密要点（客户端必须实现）

1. **必须完整下载后再解密**，加密流不支持边下边播。
2. 解析 MP4：`moov/trak/mdia/minf/stbl` 下用 `stsz` 取每个 sample 的长度与偏移，用 `senc` 取每个 sample 的 8 字节 IV。
3. 每个 sample 的 IV 转成 16 字节计数器：**前 8 字节原样，后 8 字节补 0**。
4. 用 `encrypt.key` 初始化 `AES/CTR/NoPadding`，**每个 sample 都要重新 `init` 重置计数器**，不能连续解密整段。
5. 逐 sample 解密后回写 `mdat`，把 `stsd` 中的 `enca` 改回 `mp4a` 并删除 `sinf`，即得到标准 `.m4a`。
6. `quality=lossless` 是 FLAC-in-MP4，需要按 `dfLa` 重建 `.flac`（`fLaC` + `dfLa` 内容 + 各 sample）。

> 完整可运行的 Android（Kotlin）实现、自检清单与排错表见仓库 `docs/qs-drm-playback-android.md`。
> 未解密直接播放的表现：全曲噪音，或只有开头几秒正常。

### 18.2 lyric 歌词

```
http://127.0.0.1:8080/api/music/qs?select=lyric&id=7268065202525964346
http://127.0.0.1:8080/api/music/qs?select=lyric&id=7268065202525964346&echo=text
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "7268065202525964346",
        "lyric": "[00:02.33]她一个月前失去了哥哥\n[00:07.50]...",
        "word_lyric": [
            {
                "start": 2330,
                "end": 7500,
                "text": "She lost her brother a month ago",
                "words": [
                    { "start": 2330, "end": 2780, "text": "She " },
                    { "start": 2780, "end": 3200, "text": "lost " },
                    { "start": 3200, "end": 3520, "text": "her " }
                ]
            }
        ]
    }
}
```

- `lyric`：整段 LRC 文本，与旧版一致。
- `word_lyric`：逐字歌词，按行返回；`start` / `end` 为该行起止毫秒，`words` 为每个词的起止毫秒。
  某行没有逐字时间轴时 `words` 为空数组。数据取自分享页 SSR，不额外请求上游。
- `echo=text` 时直接输出 LRC 文本（无歌词输出空响应体）；JSON 模式下无歌词返回 `code=-1, msg=暂无歌词`。

### 18.3 comment 评论

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `id` | 是 | — | 歌曲 id |
| `page` | 否 | `1` | 页码 |
| `num` | 否 | `20` | 每页条数 |

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "7268065202525964346",
        "total": 1234,
        "list": [
            { "num": 1, "avatar": "https://...jpg", "nick": "用户", "content": "好听", "praise_num": 12, "time": "2024-01-01 00:00:00" }
        ]
    }
}
```

### 18.4 search 搜索歌曲列表

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `msg` | 是 | — | 搜索关键词 |
| `page` | 否 | `1` | 只返回首屏；`page>1` 返回 `code=-1` |
| `num` | 否 | `20` | 条数，最大 50 |

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1, "title": "晴天", "song": "晴天", "singer": "周杰伦",
            "cover": "https://...jpg", "id": "7268065202525964346", "mv_vid": "",
            "media_id": "7268065202525964346", "album_id": "7268065202525964330",
            "link": "https://music.douyin.com/qishui/share/track/7268065202525964346",
            "album_name": "叶惠美"
        }
    ]
}
```

### 18.5 feed 刷歌（随机）

无需歌曲 id，每次调用返回一首随机歌曲，返回结构与 `select=play` 完全一致（含 `type`、`data.encrypt`）。

```
http://127.0.0.1:8080/api/music/qs?select=feed
http://127.0.0.1:8080/api/music/qs?select=feed&quality=highest
```

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `quality` | 否 | `highest` | 音质档位，取值同 `play` |
| `cookie` | 否 | — | 汽水 Cookie；不传用号池 `ck`，都为空则匿名取音源 |

- 实现方式：请求官方发现页 `/luna/pc/feed/song-tab`（需签名服务）拿 6 条推荐，随机排序后依次按 `play` 流程取音源，最多尝试 3 首。
- 该接口为随机结果，**不参与结果缓存**，每次调用返回不同歌曲；重复曲目属正常现象。
- 签名服务不可用或推荐为空时返回 `code=-1, msg=刷歌失败，请稍后重试`。

### 18.6 quality 查看音质

```
http://127.0.0.1:8080/api/music/qs?select=quality&id=7255195662504740866
```

`id` 必填。必须能取到汽水 Cookie（参数 `cookie` 或号池 `ck`），实现上走官方 `track_v2` 读取该曲真实提供的档位。

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": {
        "id": "7255195662504740866",
        "song": "瞬",
        "title": "瞬",
        "singer": "郑润泽",
        "album_id": "7255195662503987202",
        "album_name": "瞬",
        "cover": "https://p3-luna.douyinpic.com/...jpg",
        "qualities": [
            { "type": "medium",   "name": "标准音质",   "ext": "mp4", "br": 68192,  "size": 2428741,  "sample_rate": 44100, "available": true },
            { "type": "higher",   "name": "较高音质",   "ext": "mp4", "br": 132187, "size": 4707945,  "sample_rate": 44100, "available": true },
            { "type": "highest",  "name": "极高音质",   "ext": "mp4", "br": 260209, "size": 9267540,  "sample_rate": 44100, "available": true },
            { "type": "hi_res",   "name": "Hi-Res",     "ext": "mp4", "br": 320544, "size": 11416954, "sample_rate": 44100, "available": true },
            { "type": "spatial",  "name": "沉浸环绕声", "ext": "mp4", "br": 321453, "size": 11449087, "sample_rate": 44100, "available": true },
            { "type": "lossless", "name": "无损 FLAC",  "ext": "mp4", "br": 819844, "size": 29199367, "sample_rate": 44100, "available": true }
        ]
    }
}
```

字段说明：

| 字段 | 说明 |
| --- | --- |
| `type` | 档位标识，**可直接作为 `play` / `feed` 的 `quality` 回传** |
| `name` | 展示名，可直接渲染 |
| `ext` | 容器扩展名。`lossless` 虽标为 `mp4`，实为 FLAC-in-MP4，解密重建后应存为 `.flac` |
| `br` | 码率（bps），`lossless` 档为 819844 左右 |
| `size` | 文件字节数 |
| `sample_rate` | 采样率（Hz），上游未返回时为 `0` |
| `available` | 是否取到可用直链 |

各档实测（《瞬》，与上表一致）：

| type | name | br | size |
| --- | --- | --- | --- |
| `medium` | 标准音质 | 68192 | 2428741 |
| `higher` | 较高音质 | 132187 | 4707945 |
| `highest` | 极高音质 | 260209 | 9267540 |
| `hi_res` | Hi-Res | 320544 | 11416954 |
| `spatial` | 沉浸环绕声 | 321453 | 11449087 |
| `lossless` | 无损 FLAC | 819844 | 29199367 |

- 只返回该曲**真实提供**的档位，部分曲目没有 `hi_res` / `spatial` / `lossless`，此时不要假设固定 6 档。
- 未配置 Cookie 返回 `code=-7, msg=获取失败，请先配置汽水音乐账号Cookie`；这是为了避免把匿名试听音源的尺寸误当成整曲档位。
- 详情取不到返回 `code=-7, msg=获取失败，可能存在版权问题`。
- 缺 `id` 返回 `code=-2, msg=请输入id参数`。

## 十九、哔哩哔哩（/api/music/bili）

`select` 取值：`search`（缺省）/ `play` / `mv` / `comment`；视频 id 取参顺序 `id` > `bvid` > `vid`。
游客凭证（`buvid3` / `buvid4`）与 wbi 签名密钥由网关自动获取并**进程内缓存 6 小时**，无需配置 Cookie，也不需要号池。

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | `search` / `play` / `mv` / `comment`，大小写不敏感 |
| `id` | play / mv / comment 必填 | — | BV 号，兼容 `bvid` / `vid` |
| `msg` | search 必填 | — | 搜索关键词 |
| `page` | 否 | search `1` / comment `0` | 页码 |
| `num` | 否 | `20` | 条数 |
| `hot` | 否 | 热门 | 仅 comment：未传或非 `0` 按热门排序，传 `0` 按最新 |
| `cookie` | 否 | — | 可选，传入后按该 Cookie 单独缓存签名与凭证 |

### 19.1 search 搜索视频

```
http://127.0.0.1:8080/api/music/bili?select=search&msg=晴天&page=1&num=20
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        { "id": "BV1xx411c7mD", "title": "周杰伦《晴天》", "singer": "UP主", "album_name": "", "cover": "https://...jpg" }
    ]
}
```

缺 `msg` 返回 `code=-2, msg=请输入msg参数`，`data` 为 `[]`。

### 19.2 play 点歌

```
http://127.0.0.1:8080/api/music/bili?select=play&id=BV1xx411c7mD
```

```json
{
    "code": 0,
    "msg": "",
    "type": "audio",
    "data": {
        "song": "BV1xx411c7mD",
        "title": "周杰伦《晴天》",
        "singer": "UP主",
        "cover": "https://...jpg",
        "id": "BV1xx411c7mD",
        "album_id": "",
        "album_name": "",
        "media_id": "",
        "mv_vid": "",
        "link": "https://www.bilibili.com/video/BV1xx411c7mD",
        "music": "https://...m4s"
    }
}
```

`type` 固定为 `audio`（无音质档位）；DASH 取最高码率音轨，无 DASH 时退回 durl。失败时 `type` 为空串、`data` 为 `[]`，`msg` 形如 `B站：视频不存在或已下架`。

### 19.3 mv 视频

```
http://127.0.0.1:8080/api/music/bili?select=mv&id=BV1xx411c7mD
```

```json
{ "code": 0, "msg": "", "data": { "vid": "BV1xx411c7mD", "name": "周杰伦《晴天》", "cover": "https://...jpg", "url": "https://...mp4", "size": 12345678 } }
```

### 19.4 comment 评论

```
http://127.0.0.1:8080/api/music/bili?select=comment&id=BV1xx411c7mD&page=0&num=20&hot=1
```

```json
{
    "code": 0,
    "msg": "",
    "data": {
        "total": 100,
        "list": [
            { "id": "123", "root_id": "0", "nick": "用户", "avatar": "https://...jpg", "content": "好听", "praise_num": 10, "time": "2024-01-01 00:00:00", "hot": true, "sticky": false }
        ],
        "has_more": false
    }
}
```

### 19.5 错误码

| code | 说明 |
| --- | --- |
| `-2` | 缺少 `msg` / `id` 参数 |
| `-1` | 视频不存在、取不到分P、播放地址失败、没有可播放音轨 |

## 二十、波点音乐（/api/music/bd）

波点为酷我系音源：**歌曲 id 与酷我 rid 相同**，搜索走波点自有接口，点歌、歌词、音质与酷我一致。

| 参数 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- |
| `select` | 否 | `search` | `search` / `play` / `lyric` / `quality` |
| `msg` | search 必填 | — | 搜索关键词；`play` 中与 `n` 搭配使用 |
| `id` | play / lyric / quality 可用 | — | 歌曲 id（酷我 rid） |
| `n` | 否 | — | `play` 中按搜索结果第 n 首点歌 |
| `page` | 否 | `1` | 搜索结果页码 |
| `num` | 否 | `20` | 搜索条数 |
| `type` | 否 | `2000kflac` | 音质档位，见上表 |
| `adaptive` | 否 | `false` | 目标音质不可用时降级为 `128kmp3` |

### 20.1 search 搜索歌曲

```
http://127.0.0.1:8080/api/music/bd?select=search&msg=晴天&page=1&num=20
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "data": [
        {
            "num": 1,
            "title": "晴天",
            "song": "晴天",
            "singer": "周杰伦",
            "cover": "https://img4.kuwo.cn/star/albumcover/700/...jpg",
            "id": "228908",
            "album_mid": "1293",
            "album_name": "叶惠美",
            "link": "https://www.kuwo.cn/play_detail/228908",
            "mv_vid": "",
            "media_mid": ""
        }
    ]
}
```

### 20.2 play 点歌

```
http://127.0.0.1:8080/api/music/bd?select=play&msg=晴天&n=1&type=2000kflac
http://127.0.0.1:8080/api/music/bd?select=play&id=228908&type=320kmp3
```

```json
{
    "code": 0,
    "msg": "获取成功",
    "type": "2000kflac",
    "data": {
        "num": 1,
        "song": "晴天",
        "title": "晴天",
        "singer": "周杰伦",
        "cover": "http://img1.kwcdn.kuwo.cn/star/albumcover/240/...jpg",
        "id": "228908",
        "album_mid": "1293",
        "album_name": "叶惠美",
        "link": "https://www.kuwo.cn/play_detail/228908",
        "music": "http://...mp3?...&API=your-domain.com"
    }
}
```

### 20.3 lyric 歌词

```
http://127.0.0.1:8080/api/music/bd?select=lyric&id=228908
```

返回 `{"code":0,"msg":"获取成功","data":{"id":"228908","lyric":"[00:00.00]..."}}`，`echo=text` 时直接输出 LRC 文本。

### 20.4 quality 音质列表

```
http://127.0.0.1:8080/api/music/bd?select=quality&id=228908
```

返回歌曲信息与各档位可用性；`size` 取自桌面端 `musicpay.kuwo.cn/music.pay` 的 `MINFO` / `N_MINFO`（约数），`available` 即 `size > 0`，只需 1 次上游请求。

### 20.5 差异与错误码

| code | 说明 |
| --- | --- |
| `-2` | 缺少 `msg` / `id` 参数，或 `select` 不支持（无 `mv` / `comment`） |
| `-1` | 未搜索到相关内容 |
| `-3` | 波点接口请求失败 |
| `-4` | `play` 中 `n` 超出搜索结果范围 |
| `-6` | 播放地址获取失败（音质不存在或版权限制），可开启 `adaptive` 降级 |
| `-7` | 歌曲详情获取失败（可能存在版权问题） |

## 二十一、苹果音乐（/api/music/am）

苹果音乐没有公开的播放直链接口，本项目通过 Apple 网页版 `amp-api-edge.music.apple.com` 获取曲库数据；developer token 由服务端从 `music.apple.com` 首页主脚本中内嵌的 JWT 自动提取并缓存（失效或遇到 401/403 自动刷新重试一次），无需配置 Cookie。

### 21.1 请求参数

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `select` | 否 | `search`（默认）/ `song`（`detail` 亦可）/ `play` |
| `msg` | `search` 必填 | 搜索关键词 |
| `id` | `song` / `play` 必填 | Apple Music 歌曲 id（adamId，纯数字），兼容 `mid` |
| `country` | 否 | 曲库地区，默认 `us`，兼容 `storefront`；仅接受两位小写字母，非法值回落 `us` |
| `num` | 否 | `search` 返回数量，默认 `20`，范围 `1`~`25` |
| `page` | 否 | `search` 页码，默认 `1`，内部换算为 `offset=(page-1)*num` |
| `echo` | 否 | `json`（默认）/ `text`（`search` 输出纯文本） |

### 21.2 请求示例

```http
http://127.0.0.1:8080/api/music/am?select=search&msg=晴天
http://127.0.0.1:8080/api/music/am?select=search&msg=Taylor%20Swift&num=10&page=2&country=us
http://127.0.0.1:8080/api/music/am?select=search&msg=晴天&echo=text
http://127.0.0.1:8080/api/music/am?select=song&id=1673209898
http://127.0.0.1:8080/api/music/am?select=play&id=1673209898
```

### 21.3 search 返回

```json
{
  "code": 0,
  "msg": "获取成功",
  "data": [
    {
      "num": 1,
      "id": "1673209898",
      "media_id": "1673209898",
      "title": "晴天 (女版)",
      "song": "晴天 (女版)",
      "singer": "田各田各",
      "album_id": "1673209625",
      "album_name": "晴天 (女版) - Single",
      "cover": "https://is1-ssl.mzstatic.com/.../1000x1000bb.jpg",
      "duration": 198,
      "link": "https://music.apple.com/us/album/1673209625?i=1673209898"
    }
  ]
}
```

### 21.4 song 返回

```json
{
  "code": 0,
  "msg": "获取成功",
  "data": {
    "id": "1673209898",
    "media_id": "1673209898",
    "song": "晴天 (女版)",
    "title": "晴天 (女版)",
    "singer": "田各田各",
    "album_id": "1673209625",
    "album_name": "晴天 (女版) - Single",
    "cover": "https://is1-ssl.mzstatic.com/.../1000x1000bb.jpg",
    "duration": 198,
    "isrc": "FR59R2350945",
    "has_lyrics": true,
    "link": "https://music.apple.com/us/album/1673209625?i=1673209898",
    "artists": ["田各田各"]
  }
}
```

### 21.5 play 返回（加密直链）

Apple Music 音频为 FairPlay 加密，本接口不做服务端解密，直接返回带签名的加密流地址，由调用方自行解密播放：

- 优先返回 `attributes.extendedAssetUrls.enhancedHls`（HLS 母带，内含 ALAC 无损等多个音质档），`format` 为 `m3u8`。
- 没有母带时依次回落到 `plus` / `lightweightPlus` / `lightweight` / `superLightweight`（AAC-LC 加密文件），`format` 为 `m4p`。

```json
{
  "code": 0,
  "msg": "获取成功",
  "data": {
    "id": "1673209898",
    "media_id": "1673209898",
    "song": "晴天 (女版)",
    "title": "晴天 (女版)",
    "singer": "田各田各",
    "album_name": "晴天 (女版) - Single",
    "cover": "https://is1-ssl.mzstatic.com/.../1000x1000bb.jpg",
    "duration": 198,
    "url": "https://aod.itunes.apple.com/itunes-assets/HLSMusic126/.../P546400628_lossless.m3u8",
    "format": "m3u8",
    "encrypted": true,
    "urls": {
      "hls": "https://aod.itunes.apple.com/itunes-assets/HLSMusic126/.../P546400628_lossless.m3u8",
      "plus": "https://streamingaudio.itunes.apple.com/itunes-assets/Music116/.../xxx.plus.aac.a.m4p?accessKey=...",
      "lightweight_plus": "https://streamingaudio.itunes.apple.com/itunes-assets/Music116/.../xxx.lwhq.aac.a.m4p?accessKey=...",
      "lightweight": "https://streamingaudio.itunes.apple.com/itunes-assets/Music116/.../xxx.lw.aac.a.m4p?accessKey=...",
      "super_lightweight": "https://streamingaudio.itunes.apple.com/itunes-assets/Music116/.../xxx.slw.aac.a.m4p?accessKey=..."
    },
    "note": "FairPlay 加密音频，直链带签名且有时效，需自行解密后播放"
  }
}
```

> 直链由苹果签发，带时效与 IP/UA 校验，建议拿到后尽快使用，不要长期缓存。

### 21.6 错误码

| code | 说明 |
| --- | --- |
| `-2` | 缺少 `msg` / `id`，或 `select` 不支持 |
| `-1` | 上游请求失败、歌曲不存在、详情解析失败或该歌曲没有可用加密音频流 |

## 二十二、相关文件

全部接口由 Go 网关实现，代码位于 `backend/web/modules/music`。

### 入口与路由

| 文件 | 说明 |
| --- | --- |
| `controllers/music_controller.go` | 音乐接口控制器：解析 `platform` / `select` / `echo` / `cookie`，调用平台实现并按业务码输出 |
| `routes/module_routes.go` | 注册 `GET|POST /api/music/:platform` |
| `doc/music_api.md` | 本文档（管理后台「音乐文档」页面据此渲染） |
| `platform/common/common.go` | 公共能力：HTTP 请求、JSON 解析、参数取值、业务错误码 |

### 平台实现

| 文件 | 说明 |
| --- | --- |
| `platform/qq/qq.go` | QQ 音乐 `select` 路由 |
| `platform/qq/search.go` / `play.go` / `lyric.go` / `comment.go` / `mv.go` / `keyword.go` / `playlist.go`（含 random）/ `user.go` | QQ 各 `select` 实现 |
| `platform/qq/util.go` | QQ 公共工具（Cookie、请求头、字段格式化） |
| `platform/kw/kw.go` | 酷我音乐（search / play / lyric / quality / mv） |
| `platform/kg/kg.go` | 酷狗音乐（search / play / lyric / quality / random / rank / mv / comment） |
| `platform/wy/wy.go` | 网易云音乐（search / play / lyric / quality） |
| `platform/mg/mg.go` | 咪咕音乐（search / play / lyric / quality） |
| `platform/qs/`（qs.go / play.go / trackv2.go / quality.go / feed.go / signer.go / lyric.go / comment.go / search.go / seo.go / share.go / http.go / util.go） | 汽水音乐（play 缺省 / feed / lyric / comment / search / quality），有 Cookie 走官方 track_v2 整曲（加密），无 Cookie 走免签试听 |
| `platform/bili/`（bili.go / search.go / play.go / mv.go / comment.go / wbi.go / http.go / util.go） | 哔哩哔哩（search 缺省 / play / mv / comment），内置游客凭证与 wbi 签名 |
| `platform/bd/bd.go` | 波点音乐（search / play / lyric / quality），搜索走波点接口，点歌与酷我一致 |
| `platform/joox/joox.go` | JOOX（search / play / lyric / quality），track 需 md5 签名，播放地址走移动端 music_express 按 `type` 取 1~12 档（C100/C200/C400/M500/C600/O600/M800/O800/F000/RS01/Q0M0/AIM）完整音频 |
| `platform/am/`（am.go / token.go / api.go / search.go / song.go） | 苹果音乐（search / song / play），developer token 自动提取缓存，play 返回 FairPlay 加密直链（HLS 母带优先） |

### 号池与运维

| 位置 | 说明 |
| --- | --- |
| 管理后台 → 音乐 CK | QQ / 网易云 Cookie 号池维护（增删改查、批量导入、刷新校验），接口在 `musicck` |
| 数据库 `music_ck` | 号池存储，按租户 + 平台隔离；请求未传 `cookie` 时随机取一条可用记录 |
| 环境变量 / 配置 | 网关端口、跨域白名单等由 `backend/configs` 统一配置 |