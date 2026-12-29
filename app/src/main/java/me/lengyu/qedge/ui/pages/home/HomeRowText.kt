package me.lengyu.qedge.ui.pages.home

/**
 * 首页文案注解：[title] 为行标题，[subtitle] 为静态副标题。
 * 副标题需要在运行时动态拼接时，调用处传 subtitle 覆盖注解里的静态文案。
 * [card] 标记所属卡片的 key，搜索关键词由注解自动聚合，无需另写关键词表；
 * [cardHeader] 标记该项是卡片标题行（其 title + subtitle 即卡片自身的可搜索文本）。
 */
@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class RowText(
    val title: String,
    val subtitle: String = "",
    val card: String = "",
    val cardHeader: Boolean = false
)

/**
 * 首页全部功能行的文案：卡片标题行与功能行的标题、副标题都集中在这里，是展示与搜索的唯一来源。
 * 字段值即查找注解用的 key，调用处只引用这里的常量。
 */
internal object HomeRowText {

    // ==================== QQ空间 ====================

    @field:RowText(title = "QQ空间", subtitle = "自动点赞、自动评论", card = "card_qzone", cardHeader = true)
    val CARD_QZONE = "QQ空间"

    @field:RowText(title = "空间秒赞", subtitle = "收到好友动态自动点赞(确保在前台运行)", card = "card_qzone")
    val QZONE_AUTO_LIKE = "空间秒赞"

    @field:RowText(title = "空间秒评", subtitle = "自动评论好友动态，点击修改评论内容", card = "card_qzone")
    val QZONE_AUTO_COMMENT = "空间秒评"

    @field:RowText(title = "定时发说说 +0.5天", subtitle = "定时自动发布说说，点击配置", card = "card_qzone")
    val MOOD_SCHEDULE = "定时发说说 +0.5天"

    @field:RowText(title = "发布后删除说说", subtitle = "定时说说发布成功 5 秒后自动删除该条说说，默认关闭", card = "card_qzone")
    val MOOD_DELETE_AFTER = "发布后删除说说"

    // ==================== 聊天功能 ====================

    @field:RowText(title = "聊天功能", subtitle = "闪照破解、视频转泡泡等", card = "card_chat", cardHeader = true)
    val CARD_CHAT = "聊天功能"

    @field:RowText(title = "闪照破解", subtitle = "闪照直接查看，无需长按", card = "card_chat")
    val FLASH_PIC_BYPASS = "闪照破解"

    @field:RowText(title = "表情/泡泡/视频/语音下载", subtitle = "保存至 Download/QQ/QEdge/，点击复制", card = "card_quick_actions")
    val EMOTION_DOWNLOAD = "表情/泡泡/视频/语音下载"

    @field:RowText(title = "聊天记录媒体另存", subtitle = "接管聊天记录「保存媒体」，图片/视频/语音按时间命名、文件保留原名，保存到 Download/QQ（TIM 为 Download/TIM）", card = "card_chat")
    val CHAT_HISTORY_MEDIA_SAVE = "聊天记录媒体另存"

    @field:RowText(title = "匿名接收文件", subtitle = "点击下载按钮直接下载到 Tencent/QQfile_recv（TIM 为 TIMfile_recv），不弹确认；APK 自动还原为 .apk，重名自动加序号", card = "card_chat")
    val ANONYMOUS_FILE_RECEIVE = "匿名接收文件"

    @field:RowText(title = "原生表情包下载", subtitle = "解除限制，开启QQ自带的表情包下载通道。但是会让图片带上[超级QQ秀表情]标签", card = "card_quick_actions")
    val NATIVE_EMOTION_DOWNLOAD = "原生表情包下载"

    @field:RowText(title = "视频转泡泡消息", subtitle = "发送视频时，自动替换为泡泡", card = "card_chat")
    val VIDEO_TO_BUBBLE = "视频转泡泡消息"

    @field:RowText(title = "取消拍一拍时间限制", subtitle = "解除拍一拍时间限制", card = "card_chat")
    val ANTI_POKE_DELAY = "取消拍一拍时间限制"

    @field:RowText(title = "防撤回", subtitle = "拦截QQ消息撤回，已撤回的消息依然可见", card = "card_chat")
    val PREVENT_RECALL = "防撤回"

    @field:RowText(title = "解除多选撤回上限", subtitle = "多选消息后点击撤回，一次性撤回全部选中消息", card = "card_chat")
    val MULTI_SELECT_RECALL = "解除多选撤回上限"

    @field:RowText(title = "复制卡片消息", subtitle = "在卡片上方显示自定义文案，长按复制 JSON；点击可设置文案和文字颜色", card = "card_chat")
    val COPY_ARK_MESSAGE = "复制卡片消息"

    @field:RowText(title = "长按发送发卡片", subtitle = "长按发送按钮将输入框内JSON作为卡片消息发送", card = "card_chat")
    val LONG_CLICK_SEND_CARD = "长按发送发卡片"

    @field:RowText(title = "消息复读", subtitle = "点击可复读，长按可复制链接、查看原始消息、解析视频分享链接", card = "card_chat")
    val REPEAT_MSG = "消息复读"

    @field:RowText(title = "复读方式", subtitle = "点击选择复读内容、单击/双击触发手势与按钮显示方式", card = "card_chat")
    val REPEAT_MODE = "复读方式"

    @field:RowText(title = "灰字消息删除", subtitle = "长按灰字提示（如加入群聊、撤回提示）弹出操作，可删除该条消息", card = "card_quick_actions")
    val GRAY_TIP_DELETE = "灰字消息删除"

    @field:RowText(title = "AI表情标签", subtitle = "发送纯表情包时自动带上AI表情标签", card = "card_chat")
    val EMOTION_AI_TAG = "AI表情标签"


    @field:RowText(title = "篡改发送图片比例", subtitle = "修改发送图片的宽高比例，点击配置", card = "card_chat")
    val IMAGE_RATIO = "篡改发送图片比例"

    @field:RowText(title = "语音消息倍速播放", subtitle = "修改语音消息播放倍速，点击修改", card = "card_chat")
    val VOICE_SPEED = "语音消息倍速播放"

    @field:RowText(title = "语音强制免提", subtitle = "语音消息强制扬声器播放，不走听筒", card = "card_chat")
    val FORCE_SPEAKER = "语音强制免提"

    @field:RowText(title = "图片外显自定义", subtitle = "自定义图片外显文案或接口，点击配置", card = "card_chat")
    val IMAGE_SUMMARY = "图片外显自定义"

    @field:RowText(title = "TIM卡片阻断绕过", subtitle = "解除低版本TIM对Ark卡片跳转的限制", card = "card_chat")
    val TIM_ARK_CARD_BYPASS = "TIM卡片阻断绕过"

    @field:RowText(title = "屏蔽TIM我的页游戏/农场", subtitle = "隐藏TIM「我的」页底部的游戏中心和经典农场入口", card = "card_purify")
    val TIM_MINE_HIDE_GAME_FARM = "屏蔽TIM我的页游戏/农场"

    @field:RowText(title = "解除输入框字数上限", subtitle = "解除聊天输入框字数限制，可输入超长文本（重启QQ生效）", card = "card_chat")
    val FORCE_INPUT_NO_LIMIT = "解除输入框字数上限"

    @field:RowText(title = "自定义输入提示", subtitle = "自定义聊天输入框的灰字提示语，点击配置", card = "card_chat")
    val INPUT_HINT = "自定义输入提示"

    @field:RowText(title = "强制显示输入框全屏按钮", subtitle = "强制全屏输入按钮始终显示，不随行数隐藏", card = "card_quick_actions")
    val FORCE_FULLSCREEN_BTN = "强制显示输入框全屏按钮"

    @field:RowText(title = "自定义群地点", subtitle = "修改群地点页面添加输入框，输入后直接保存", card = "card_quick_actions")
    val GROUP_LOCATION_EDIT = "自定义群地点"

    // ==================== 好友功能 ====================

    @field:RowText(title = "好友功能", subtitle = "好友管理、删除通知、自动同意等", card = "card_friend", cardHeader = true)
    val CARD_FRIEND = "好友功能"

    @field:RowText(title = "好友多选删除", subtitle = "长按联系人页右上角「添加」按钮进入好友管理；点击本行也可直接打开", card = "card_friend")
    val FRIEND_MANAGE = "好友多选删除"

    @field:RowText(title = "删除好友通知", subtitle = "收到删除好友回调时弹出QQ通知，点击查看所有删除好友列表", card = "card_friend")
    val DELETE_FRIEND_NOTIFY = "删除好友通知"

    @field:RowText(title = "好友自动同意", subtitle = "收到好友申请时按条件自动同意，点击配置条件", card = "card_friend")
    val FRIEND_AUTO_AGREE = "好友自动同意"

    // ==================== QQ净化 ====================

    @field:RowText(title = "QQ净化", subtitle = "屏蔽广告、多余入口与干扰信息", card = "card_purify", cardHeader = true)
    val CARD_PURIFY = "QQ净化"

    @field:RowText(title = "屏蔽QQ秀/AI头像", subtitle = "屏蔽QQ秀与AI头像相关显示", card = "card_purify")
    val DISABLE_AI_AVATAR = "屏蔽QQ秀/AI头像"

    @field:RowText(title = "屏蔽QQ宠物小Q", subtitle = "关闭聊天页的小Q宠物图标、悬浮气泡和设置开关，并阻止其读取聊天内容生成互动", card = "card_purify")
    val DISABLE_QMATE = "屏蔽QQ宠物小Q"

    @field:RowText(title = "屏蔽小Q", subtitle = "关闭小Q入口：长按消息的「问小Q」、加号面板入口与消息列表/转发里的小Q", card = "card_purify")
    val DISABLE_QBAO = "屏蔽小Q"

    @field:RowText(title = "屏蔽虚拟形象", subtitle = "移除表情面板中的「虚拟形象」页签", card = "card_purify")
    val HIDE_VIRTUAL_AVATAR = "屏蔽虚拟形象"

    @field:RowText(title = "移除超级表情", subtitle = "移除表情面板中的「超级表情」页签", card = "card_purify")
    val HIDE_SUPER_EMOTION = "移除超级表情"

    @field:RowText(title = "屏蔽AI/超级表情尾标", subtitle = "聊天页不再显示 AI 表情、超级表情的尾标，点击也不会打开表情面板", card = "card_purify")
    val HIDE_EMOTICON_TAIL = "屏蔽AI/超级表情尾标"

    @field:RowText(title = "屏蔽群会员铭牌/徽章", subtitle = "群聊消息昵称旁不再显示会员铭牌和群聊徽章，点击选择要屏蔽的项", card = "card_purify")
    val HIDE_GROUP_VIP_BADGE = "屏蔽群会员铭牌/徽章"

    @field:RowText(title = "隐藏合养秋秋人入口", subtitle = "隐藏好友单聊标题栏右侧的「合养秋秋人」图标", card = "card_purify")
    val HIDE_QMATE_TITLE_ICON = "隐藏合养秋秋人入口"

    @field:RowText(title = "隐藏好友装扮提示", subtitle = "聊天页不再显示对方更换气泡/背景等装扮的豆腐块提示", card = "card_purify")
    val HIDE_DRESS_BEANCURD = "隐藏好友装扮提示"

    @field:RowText(title = "屏蔽聊天页 Q宠", subtitle = "聊天页不再显示贴边浮动的 Q宠，也不会双击进入 Q宠主页", card = "card_purify")
    val HIDE_AIO_PET = "屏蔽聊天页 Q宠"

    @field:RowText(title = "APK.1 识别为安装包", subtitle = "QQ 收到 APK 会自动改名为 xxx.apk.1（本地重名落盘为 xxx.apk (1).1），开启后仍按安装包显示并可直接安装", card = "card_purify")
    val APK1_AS_APK = "APK.1 识别为安装包"

    @field:RowText(title = "移除QQ首页和聊天页广告", subtitle = "移除QQ首页顶部横幅、聊天页元宝入口等广告", card = "card_purify")
    val REMOVE_ADS = "移除QQ首页和聊天页广告"

    @field:RowText(title = "精简我的页", subtitle = "移除QQ「我的」页中不需要的入口，点击右侧「选择」勾选", card = "card_purify")
    val SIMPLIFY_DRAWER = "精简我的页"

    @field:RowText(title = "空间信息流去广告", subtitle = "屏蔽QQ空间信息流中的卡片、Delta、模板、轮播、直播与推荐广告", card = "card_purify")
    val QZONE_FEED_AD_BLOCK = "空间信息流去广告"

    @field:RowText(title = "屏蔽频道信息流广告", subtitle = "频道信息流中的广告卡片直接隐藏，不再展示", card = "card_purify")
    val GUILD_FEED_AD_BLOCK = "屏蔽频道信息流广告"

    @field:RowText(title = "收藏显示QQ号", subtitle = "收藏列表和详情页在昵称旁显示作者QQ号，方便找人", card = "card_system")
    val FAV_SHOW_QQ = "收藏显示QQ号"

    @field:RowText(title = "解除QQ收藏预览/分享拦截", subtitle = "清除收藏的安全打击标记，受限收藏不再提示「该收藏暂不支持预览」，可正常预览、分享和发送", card = "card_system")
    val FAV_UNLOCK_PREVIEW = "解除QQ收藏预览/分享拦截"

    @field:RowText(title = "收藏语音长按导出", subtitle = "收藏列表或语音详情页长按语音条，自动把语音保存到 QEdge/Ptts 目录并提示路径", card = "card_quick_actions")
    val FAV_AUDIO_EXPORT = "收藏语音长按导出"

    @field:RowText(title = "收藏语音多选发送", subtitle = "收藏里勾选语音后发送，由本模块取音频文件直接发出，不再提示「该类型暂不支持发送」", card = "card_system")
    val FAV_AUDIO_SEND = "收藏语音多选发送"

    @field:RowText(title = "屏蔽链接信息卡片", subtitle = "收到链接时，自动屏蔽", card = "card_purify")
    val REMOVE_LINK_INFO = "屏蔽链接信息卡片"

    @field:RowText(title = "入群破冰欢迎净化", subtitle = "自己入群不再弹新人欢迎卡片；他人入群的欢迎入口可隐藏或禁止自动展开，点击设置", card = "card_purify")
    val BLOCK_ICE_BREAK_WELCOME = "入群破冰欢迎净化"

    @field:RowText(title = "禁用聊天页左滑", subtitle = "聊天页左滑不再进入群应用或聊天关系页面", card = "card_purify")
    val DISABLE_AIO_LEFT_SWIPE = "禁用聊天页左滑"

    @field:RowText(title = "禁用首页下拉小程序", subtitle = "保留短距离下拉刷新，长距离下拉不再呼出小程序面板", card = "card_purify")
    val DISABLE_HOME_PULL_DOWN = "禁用首页下拉小程序"

    @field:RowText(title = "液态玻璃底栏", subtitle = "用液态玻璃底栏替换QQ原生底部导航栏，图标取自QQ原生底栏（重启QQ生效）", card = "card_purify")
    val GLASS_BOTTOM_TAB_BAR = "液态玻璃底栏"

    // ==================== 装逼功能 ====================

    @field:RowText(title = "装逼功能", subtitle = "只改显示、不改真实数据，纯娱乐，别当真", card = "card_showoff", cardHeader = true)
    val CARD_SHOWOFF = "装逼功能"

    @field:RowText(title = "改钱包余额", subtitle = "长按钱包里的余额或Q币，随手写个数字，看着开心；只改显示，真钱一分不动", card = "card_showoff")
    val FAKE_WALLET_BALANCE = "改钱包余额"

    // ==================== 资料卡 ====================

    @field:RowText(title = "资料卡", subtitle = "上传透明头像等，名片回赞", card = "card_profile", cardHeader = true)
    val CARD_PROFILE = "资料卡"

    @field:RowText(title = "半透明头像上传", subtitle = "可上传(群)头像、名片等，不用则关", card = "card_profile")
    val TRANSPARENT_AVATAR = "半透明头像上传"

    @field:RowText(title = "名片自动回赞", subtitle = "收到名片点赞自动回赞", card = "card_profile")
    val PROFILE_AUTO_LIKE_BACK = "名片自动回赞"

    @field:RowText(title = "长按点赞图标一键满赞", subtitle = "长按访客/资料卡点赞图标，自动点满今日赞；脚本点赞时不会触发", card = "card_profile")
    val ONE_KEY_VOTE = "长按点赞图标一键满赞"

    @field:RowText(title = "TIM资料卡点赞", subtitle = "TIM资料卡昵称后显示点赞图标：点击赞一次，长按赞满", card = "card_profile")
    val TIM_PROFILE_VOTE = "TIM资料卡点赞"

    @field:RowText(title = "TIM资料卡美化", subtitle = "把TIM好友资料卡换成自定义简洁卡片页，补齐基础资料、账号互动和操作按钮", card = "card_profile")
    val TIM_PROFILE_REDESIGN = "TIM资料卡美化"

    @field:RowText(title = "动态头像", subtitle = "点开弹窗切图预览：APNG 按原速播放，GIF/视频自动转 APNG，圆形叠加在原头像上方", card = "card_profile")
    val ENABLE_DYNAMIC_AVATAR = "动态头像"

    @field:RowText(title = "上传Zplan头像", subtitle = "zplan，弹窗里切换普通（原图直传）/ 盾牌（上方形下圆弧，取中心约77%放大）/ 圆形，盾牌边长和圆形直径 = 普通头像 ÷ 0.85。先预览再上传，开着头像挂件时失效", card = "card_profile")
    val UPLOAD_ZPLAN_AVATAR = "Zplan头像（普通/盾牌/圆形）"

    // ==================== 等级加速 ====================

    @field:RowText(title = "等级加速", subtitle = "00:00时自动空间打卡，qq日签打卡，大会员签到，自动加好友", card = "card_level", cardHeader = true)
    val CARD_LEVEL = "等级加速"

    @field:RowText(title = "空间等级签到", subtitle = "自动执行空间打卡 +0.5天", card = "card_level")
    val QZONE_CHECKIN = "空间等级签到"

    @field:RowText(title = "签到配图", subtitle = "自定义空间签到说说的配图，点击设置", card = "card_level")
    val CHECKIN_IMAGE = "签到配图"

    @field:RowText(title = "签到后删除说说", subtitle = "签到成功 5 秒后自动删除该条说说，默认关闭", card = "card_level")
    val CHECKIN_DELETE_AFTER = "签到后删除说说"

    @field:RowText(title = "QQ 日签打卡", subtitle = "自动执行日签打卡 +0.5天", card = "card_level")
    val DAILY_SIGN = "QQ 日签打卡"

    @field:RowText(title = "大会员签到", subtitle = "自动执行（无需开通大会员） +0.5天", card = "card_level")
    val BIG_VIP_CHECKIN = "大会员签到"

    @field:RowText(title = "QQ 福利签到", subtitle = "自动签到领福利，签到可领QQ SVIP和 等级加速", card = "card_level")
    val WELFARE_CHECKIN = "QQ 福利签到"

    @field:RowText(title = "每日登录经典农场", subtitle = "后台静默拉起农场完成每日登录，不显示界面、会影响使用（强制卡帧一秒左右）", card = "card_level")
    val FARM_LOGIN = "每日登录经典农场"


    @field:RowText(title = "自动加好友", subtitle = "自动添加3个好友 +1.5天", card = "card_level")
    val AUTO_ADD_FRIEND = "自动加好友"

    @field:RowText(title = "空间浏览", subtitle = "浏览好友说说10条 +0.5天", card = "card_level")
    val SPACE_BROWSE = "空间浏览"

    // ==================== 应用保活 ====================

    @field:RowText(title = "应用保活", subtitle = "应用保活，保持进程可见，可能会高耗电", card = "card_keepalive", cardHeader = true)
    val CARD_KEEPALIVE = "应用保活"

    @field:RowText(title = "悬浮球保活", subtitle = "复用 MCP 悬浮球，保持进程可见；MCP 开启时自动打开", card = "card_keepalive")
    val KEEP_ALIVE_BALL = "悬浮球保活"

    @field:RowText(title = "后台通知", subtitle = "低优先级通知，轻量保活", card = "card_keepalive")
    val KEEP_ALIVE_BACKGROUND = "后台通知"

    // ==================== 基础配置 ====================

    @field:RowText(title = "基础配置", subtitle = "禁用QQ修复补丁、日志上报等系统级功能", card = "card_system", cardHeader = true)
    val CARD_SYSTEM = "基础配置"

    @field:RowText(title = "禁用QQ修复补丁", subtitle = "拦截并禁用QQ的修复补丁机制，从而更稳定地使用QEdge", card = "card_system")
    val ANTI_QFIX_PATCH = "禁用QQ修复补丁"

    @field:RowText(title = "禁用QQ日志上报", subtitle = "拦截SSO上报并禁用QQ日志上传，可防止模块报错数据一并上传被服务器检测", card = "card_system")
    val ANTI_REPORT = "禁用QQ日志上报"

    @field:RowText(
        title = "解锁本地会员",
        subtitle = "强制本地QQ超级会员/VIP/SVIP，目前可用于开启QQ自带的自动语音转文字、解除表情包收藏500的限制、解除语音发送时长限制、解除每日文件上传限制，其他的自己去测试。会员不会在主页显示。",
        card = "card_system"
    )
    val FORCE_VIP = "解锁本地会员"

    @field:RowText(title = "解除风险网页拦截", subtitle = "点击消息中链接时不再拦截风险网页", card = "card_system")
    val REMOVE_RISK_WEBPAGE = "解除风险网页拦截"

    @field:RowText(title = "拦截网页安全检测", subtitle = "阻止WebView截图上传识别，跳过网页安全OCR检测", card = "card_system")
    val DISABLE_WEB_SECURITY_CHECK = "拦截网页安全检测"

    @field:RowText(title = "浏览器JS接口放行", subtitle = "允许自定义域名使用JS调用QQ的mqq和内部接口，点击配置", card = "card_system")
    val WEB_JS_ALLOWLIST = "浏览器JS接口放行"

    @field:RowText(title = "解除登录显示非官方应用", subtitle = "修复重签名应用授权QQ登录时提示非官方应用", card = "card_system")
    val AUTH_SIGN_MAP = "解除登录显示非官方应用"

    @field:RowText(title = "拦截安全校验(谨慎开启)", subtitle = "屏蔽重打包检测、签名校验与APK版本读取（可能导致其他功能异常）", card = "card_system")
    val DISABLE_SEC_CHECK = "拦截安全校验(谨慎开启)"

    @field:RowText(title = "解除扫码限制", subtitle = "解除长按识别或从相册中扫描二维码时的风险检查", card = "card_system")
    val REMOVE_QRCODE_CHECK = "解除扫码限制"

    @field:RowText(title = "跳过扫码确认等待时间", subtitle = "忽略倒计时，扫码确认按钮可直接点击确认登录", card = "card_system")
    val SKIP_SCAN_WAIT = "跳过扫码确认等待时间"

    @field:RowText(title = "分屏允许扫码", subtitle = "分屏/小窗下也允许打开扫一扫，绕过QQ的多窗口限制", card = "card_system")
    val SPLIT_SCREEN_SCAN = "分屏允许扫码"

    @field:RowText(title = "绕过资料卡封禁", subtitle = "强制显示被封禁用户的 QQ 资料卡主页，绕过封禁拦截弹窗", card = "card_system")
    val BYPASS_PROFILE_BAN = "绕过资料卡封禁"

    @field:RowText(title = "查看被封禁群聊", subtitle = "解除被封禁群聊无法进入查看资料的限制（仅QQ）", card = "card_system")
    val ALLOW_VIEW_BLOCKED_TROOP = "查看被封禁群聊"

    @field:RowText(title = "QLog日志重定向/拦截", subtitle = "QQ日志拦截或重定向，点击选择模式", card = "card_quick_actions")
    val QLOG_REDIRECT = "QLog日志重定向/拦截"

    @field:RowText(title = "强制模块Toast", subtitle = "接管QQ原生Toast，改用模块样式弹出提示", card = "card_system")
    val FORCE_MODULE_TOAST = "强制模块Toast"

    @field:RowText(title = "自定义背景图", subtitle = "开启后用系统文件管理器选图作为背景，未选图时使用默认明暗主题", card = "card_module_config")
    val BG_IMAGE = "自定义背景图"

    // ==================== 模块配置 ====================

    @field:RowText(title = "模块配置", subtitle = "DexKit 缓存状态检查与重建、数据备份、聊天页面板与脚本入口", card = "card_module_config", cardHeader = true)
    val CARD_MODULE_CONFIG = "模块配置"

    @field:RowText(title = "重建 DexKit 缓存", subtitle = "清除当前缓存并重新扫描宿主方法，缺失项会列在上方", card = "card_module_config")
    val REBUILD_DEXKIT_CACHE = "重建 DexKit 缓存"

    @field:RowText(title = "数据备份", subtitle = "把模块数据打包到 Documents/QQ/（跳过 cache/log/temp/media）", card = "card_module_config")
    val DATA_BACKUP = "数据备份"

    @field:RowText(title = "恢复备份", subtitle = "选择备份 zip，校验为 QEdge 数据后覆盖写回模块数据目录（不删除已有文件）", card = "card_module_config")
    val DATA_RESTORE = "恢复备份"

    @field:RowText(title = "聊天页脚本菜单入口", subtitle = "长按聊天页对应按钮打开脚本菜单（重新进入聊天页生效），点击更改", card = "card_module_config")
    val CHAT_SCRIPT_ENTRY = "聊天页脚本菜单入口"

    @field:RowText(title = "综合面板（表情/语音/视频）", subtitle = "打开后长按聊天页对应按钮打开综合面板", card = "card_module_config")
    val MEDIA_PANEL = "综合面板（表情/语音/视频）"

    @field:RowText(title = "综合面板入口", subtitle = "长按聊天页对应按钮打开综合面板，点击更改", card = "card_module_config")
    val MEDIA_PANEL_ENTRY = "综合面板入口"

    @field:RowText(title = "快捷功能", subtitle = "一些常用操作的快捷入口", card = "card_quick_actions", cardHeader = true)
    val CARD_QUICK_ACTIONS = "快捷功能"

    @field:RowText(title = "强制打开群主页", subtitle = "输入群号，直接打开该群的主页", card = "card_quick_actions")
    val FORCE_OPEN_GROUP = "强制打开群主页"

    @field:RowText(title = "强制打开主页", subtitle = "输入 QQ 号，直接打开该用户的主页", card = "card_quick_actions")
    val FORCE_OPEN_PROFILE = "强制打开主页"

    @field:RowText(title = "包体拦截", subtitle = "拦截 QQ 收发包体并解析为 JSON，保存到 log/ProtoBuffer/", card = "card_quick_actions")
    val PROTO_BUFFER_CAPTURE = "包体拦截"

    @field:RowText(title = "包体拦截过滤列表", subtitle = "不解析的噪音 serviceCmd，收发包只记长度摘要", card = "card_quick_actions")
    val PROTO_BUFFER_FILTER = "包体拦截过滤列表"
}

/** 全部注解：key -> 注解，lazy 扫描 [HomeRowText] 的字段构建一次 */
private val homeRowAnnotations: List<RowText> by lazy {
    HomeRowText::class.java.declaredFields.mapNotNull { it.getAnnotation(RowText::class.java) }
}

/** 行文案索引：title -> 注解 */
private val homeRowTexts: Map<String, RowText> by lazy {
    homeRowAnnotations.associateBy { it.title }
}

/** 卡片索引：card key -> 该卡的注解（含卡片标题行） */
private val homeRowTextsByCard: Map<String, List<RowText>> by lazy {
    homeRowAnnotations.filter { it.card.isNotEmpty() }.groupBy { it.card }
}

/** 行标题：从注解读取，未登记时退回 key 本身 */
internal fun homeRowTitle(key: String): String = homeRowTexts[key]?.title ?: key

/** 行副标题：调用处传了 subtitle 则以调用处为准（动态副标题），否则用注解里的静态文案 */
internal fun homeRowSubtitle(key: String, subtitle: String? = null): String =
    subtitle ?: homeRowTexts[key]?.subtitle ?: ""

/** 卡片自身的可搜索文本：卡片标题 + 副标题（行过滤时命中则整卡所有行都显示） */
internal fun homeCardSearchText(key: String): String =
    homeRowTextsByCard[key].orEmpty()
        .firstOrNull { it.cardHeader }
        ?.let { "${it.title} ${it.subtitle}".trim() }
        .orEmpty()

/** 卡片内全部功能行标题（不含卡片标题行），用于判定整卡是否显示 */
internal fun homeCardRowTitles(key: String): List<String> =
    homeRowTextsByCard[key].orEmpty().filterNot { it.cardHeader }.map { it.title }

/** 含功能行的全部卡片 key */
internal fun homeCardKeys(): Set<String> = homeRowTextsByCard.keys
