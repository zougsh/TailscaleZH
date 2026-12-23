// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import com.tailscale.ipn.tszh.split.SplitMode

/** 五页签界面用中文文案（纯 Kotlin 常量，便于 JVM 单测；随模块逐步补充）。 */
object TszhStrings {
  const val APP_TITLE = "Tailscale中文版"
  const val BTN_CONNECT = "连接"
  const val BTN_DISCONNECT = "断开"
  const val BTN_CONNECTING = "正在连接…"
  const val BTN_DISCONNECTING = "正在断开…"
  const val BTN_GO_REGISTER = "去注册"
  const val BTN_VIEW_APPROVAL = "查看审批"
  const val ERR_VPN_PERMISSION = "需要授予 VPN 权限才能连接"
  const val ERR_CONNECT_TIMEOUT = "连接超时，请检查状态后重试"
  const val ERR_DISCONNECT_TIMEOUT = "断开超时，请检查状态后重试"
  const val VPN_SERVICE_RUNNING = "VPN 服务：已运行"
  const val VPN_SERVICE_STOPPED = "VPN 服务：未运行"
  const val NODES_REFRESH = "刷新"
  const val NODES_LOADING = "读取中…"
  const val NODES_EMPTY = "暂无节点数据"
  const val ONLINE = "在线"
  const val OFFLINE = "离线"
  const val BADGE_SELF = "本机"
  const val BADGE_EXIT = "出口"
  const val SPEEDTEST_START = "开始测试"
  const val SPEEDTEST_RUNNING = "测试中…"
  const val SPEEDTEST_EMPTY = "暂无可测速的在线节点"
  const val SPEEDTEST_HINT = "选在线节点后点「开始测试」。"
  const val NET_STATUS_LOADING = "正在体检，约几秒…"
  const val NET_STATUS_RETRY = "重新体检"
  const val NET_SECTION_BASE = "本机信息"
  const val NET_SECTION_CHECK = "网络体检"
  const val NET_SECTION_DERP = "中继延迟"
  const val NET_LABEL_HOST = "主机名"
  const val NET_LABEL_IP = "Tailscale IP"
  const val NET_LABEL_KERNEL = "内核版本"
  const val NET_LABEL_SERVER = "控制服务器"
  const val NET_LABEL_RELAY = "当前中继"
  const val NET_UDP = "UDP 打洞"
  const val NET_IPV4 = "IPv4"
  const val NET_IPV6 = "IPv6"
  const val NET_PORT_MAPPING = "端口映射"
  const val NET_NEAREST_DERP = "最近中继"
  const val NET_EMPTY_DERP = "暂无中继延迟数据"
  const val NET_DERP_NAME = "中继"
  const val NET_DERP_LATENCY = "延迟"
  const val NET_DERP_LOCATION = "位置"

  /** 只保留主版本（如 1.107.261），去掉 "-g<hash>" 之类的长后缀。 */
  fun shortKernelVersion(version: String?): String =
      version?.trim()?.substringBefore('-')?.ifBlank { null } ?: "未知"

  fun kernelVersionLine(version: String?): String =
      "依赖 tailscale：Ver ${shortKernelVersion(version)}"

  fun appVersionLine(version: String): String = "$APP_TITLE Ver$version"

  fun nodesCount(count: Int): String = "共 $count 个节点"

  fun nodeRefreshFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "刷新失败，请重试" else "刷新失败：$detail"

  fun nodeSubLine(ip: String, os: String, connLabel: String): String = "$ip · $os · $connLabel"

  fun speedtestNodeLabel(host: String, ip: String): String = "$host ($ip)"

  fun speedtestSuccessTitle(host: String): String = "✅ 可达 $host"

  fun speedtestPathLine(label: String): String = "连接方式：$label"

  fun connectFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "连接失败，请检查状态后重试" else "连接失败：$detail"

  fun disconnectFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "断开失败，请检查状态后重试" else "断开失败：$detail"

  fun netcheckFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "体检失败：未知原因" else "体检失败：$detail"

  fun unknownIfBlank(value: String?): String = if (value.isNullOrBlank()) "未知" else value

  fun labeled(label: String, value: String): String = "$label：$value"

  const val EXIT_CURRENT_TITLE = "当前出口"
  const val EXIT_CURRENT_DESC = "所有流量经它转发"
  const val EXIT_RISK = "它掉线 = 你断网，用完请关闭"
  const val EXIT_OFFLINE_WARN = "当前出口离线，可能无法上网"
  const val EXIT_NONE = "未启用（直连，最稳定）"
  const val EXIT_CLOSE_OPTION = "（关闭出口节点）"
  const val EXIT_EMPTY = "暂无可用出口节点"
  const val EXIT_APPLY = "应用"
  const val EXIT_APPLYING = "切换中…"
  const val EXIT_HINT = "切换后流量走出口节点；出口离线会断网。"
  const val EXIT_CLOSED = "已关闭出口节点"
  const val EXIT_NOT_READY = "状态尚未就绪，请稍后重试"
  const val EXIT_UNKNOWN_REJECTED = "出口已不存在或变更，请刷新后重试"

  fun exitOfflineRejected(host: String): String = "出口 $host 当前离线，启用会断网。请选在线出口或关闭。"

  fun exitEnabled(host: String): String = "已启用出口 $host"

  fun exitApplyFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "切换出口失败，请重试" else "切换出口失败：$detail"

  fun exitOptionLabel(host: String, ip: String, online: Boolean): String =
      "$host ($ip)" + if (online) "" else "（离线）"

  const val SPLIT_TITLE = "应用分流"
  const val SPLIT_ENTRY_BTN = "选择应用"
  const val SPLIT_PAGE_TITLE = "应用分流"
  const val SPLIT_PAGE_BACK = "返回"
  const val SPLIT_SEARCH_PLACEHOLDER = "搜索应用"
  const val SPLIT_MODE_ALL = "全部应用"
  const val SPLIT_MODE_EXCLUDE = "排除所选"
  const val SPLIT_MODE_INCLUDE = "仅所选"
  const val SPLIT_MDM_LOCKED = "由管理员策略锁定"
  const val SPLIT_MANAGE = "管理"
  const val VPN_ICON_CONNECTED = "VPN 已连接"
  const val VPN_ICON_DISCONNECTED = "VPN 未连接"
  const val SPLIT_HINT_ALL = "全部应用走 VPN/出口"
  const val SPLIT_HINT_EXCLUDE = "所选应用不走 VPN/出口，其余照常"
  const val SPLIT_HINT_INCLUDE = "只有所选应用走 VPN/出口；其余直连，也进不了 100.64.x 尾网"
  const val SPLIT_HINT_INCLUDE_EMPTY = "未选应用时等同全部应用"
  const val SPLIT_BUILTIN_LABEL = "系统兼容项（不可选）"
  const val SPLIT_SHOW_SYSTEM = "显示系统应用"
  const val SPLIT_SELECTED_ONLY = "只看已选择"
  const val SPLIT_APPLY = "应用"
  const val SPLIT_DIRTY_HINT = "有未应用的更改"
  const val SPLIT_DISCARD_TITLE = "放弃未应用的更改？"
  const val SPLIT_DISCARD_TEXT = "返回后未应用的更改会丢失。"
  const val SPLIT_DISCARD_OK = "放弃更改"
  const val SPLIT_APPLY_RESTART_FAILED = "已保存，但重启隧道失败，请重试"
  const val SPLIT_SAVE_FAILED = "保存设置失败，请重试"
  const val SPLIT_EMPTY_APPS = "未找到应用"
  const val SPLIT_LOADING = "正在读取应用列表…"
  const val SPLIT_LOAD_FAILED = "读取应用列表失败"
  const val SPLIT_RETRY = "重试"
  const val SPLIT_NO_APPS_TITLE = "没有读取到应用列表"
  const val SPLIT_NO_APPS_TEXT = "应用列表为空。小米/红米到「应用信息 → 权限管理」允许「获取应用列表」，返回后刷新；仍为空点「重试」。"
  const val SPLIT_OPEN_PERMISSIONS = "去授权"
  const val SPLIT_MODE_CONFIRM_TITLE = "切换分流模式？"
  const val SPLIT_MODE_CONFIRM_TEXT = "切换后已选应用会清空。"
  const val SPLIT_MODE_CONFIRM_OK = "切换"

  fun splitSummary(allowSelected: Boolean, count: Int, mdmLocked: Boolean = false): String =
      when {
        mdmLocked -> "由管理员策略锁定"
        allowSelected && count == 0 -> "全部应用走 Tailscale"
        allowSelected -> "仅 $count 个应用走 Tailscale"
        count == 0 -> "全部应用走 Tailscale"
        else -> "排除 $count 个应用"
      }

  fun splitSelectedCount(allowSelected: Boolean, count: Int): String =
      if (allowSelected) "已选 $count 个应用" else "已排除 $count 个应用"

  fun splitModeSwitched(allowSelected: Boolean): String =
      if (allowSelected) "已切换为「仅所选应用」（已清空选择）" else "已切换为「排除所选应用」（已清空选择）"

  fun splitModeHint(mode: SplitMode, count: Int): String =
      when (mode) {
        SplitMode.ALL -> SPLIT_HINT_ALL
        SplitMode.EXCLUDE -> SPLIT_HINT_EXCLUDE
        SplitMode.INCLUDE -> if (count == 0) SPLIT_HINT_INCLUDE_EMPTY else SPLIT_HINT_INCLUDE
      }

  fun splitCountLine(allowSelected: Boolean, count: Int): String =
      if (allowSelected) "已选 $count 个" else "已排除 $count 个"

  const val PREFS_SECTION_EXIT = "出口"
  const val PREFS_SECTION_NET = "网络设置"
  const val PREFS_SECTION_APP = "应用设置"
  const val PREFS_DNS_TITLE = "DNS 走 Tailscale"
  const val PREFS_DNS_SCOPE = "全局"
  const val PREFS_LAN_TITLE = "允许访问本地网络"
  const val PREFS_LAN_SCOPE = "仅走出口时"
  const val PREFS_AUTOSTART_TITLE = "开机自启动"
  const val PREFS_ALWAYS_ON_TITLE = "始终开启 VPN"
  const val PREFS_OPEN_SYSTEM_SETTINGS = "去系统设置"
  const val PREFS_AUTOCONNECT_TITLE = "启动自动连接"
  const val PREFS_LOG_TITLE = "运行日志"
  const val PREFS_LOG_BTN = "查看日志"
  const val AUTO_CONNECT_ON = "启动自动连接已开启"
  const val AUTO_CONNECT_OFF = "启动自动连接已关闭"
  const val AUTO_CONNECT_SAVE_FAILED = "保存设置失败，请重试"
  const val AUTO_START_SETTINGS_FAILED = "无法打开系统设置，请手动设置自启动"
  const val ALWAYS_ON_SETTINGS_FAILED = "无法打开 VPN 设置"

  fun dnsToggled(enabled: Boolean): String = "DNS 走 Tailscale：" + if (enabled) "已开启" else "已关闭"

  fun lanToggled(enabled: Boolean): String = "允许访问本地网络：" + if (enabled) "已开启" else "已关闭"

  fun prefsUpdateFailed(detail: String?): String =
      if (detail.isNullOrBlank()) "设置失败，请重试" else "设置失败：$detail"

  const val LOG_PAGE_TITLE = "运行日志"
  const val LOG_PAGE_BACK = "返回"
  const val LOG_PAGE_REFRESH = "刷新"
  const val LOG_PAGE_CLEAR = "清空"
  const val LOG_PAGE_SHARE = "分享"
  const val LOG_PAGE_EMPTY = "暂无日志"
  const val LOG_PAGE_PATH = "tszh-app.log（应用私有目录）"
  const val LOG_CLEAR_CONFIRM_TITLE = "清空日志"
  const val LOG_CLEAR_CONFIRM_TEXT = "清空后不可恢复。"
  const val LOG_CLEAR_CONFIRM_OK = "清空"
  const val LOG_SHARE_SUBJECT = "TailscaleZH 运行日志"
  const val LOG_READ_FAILED = "读取日志失败"
  const val LOG_CLEAR_FAILED = "清空日志失败"

  fun cancelLabel(): String = "取消"

  const val REG_CURRENT_TITLE = "当前状态"
  const val REG_LABEL_STATUS = "状态"
  const val REG_LABEL_SERVER = "服务器"
  const val REG_LABEL_SERVER_TYPE = "服务器类型"
  const val REG_ACTUAL_SERVER_UNKNOWN = "未知（未核实）"
  const val REG_REFRESH_STATUS = "刷新状态"
  const val REG_LOGOUT_BTN = "退出登录"
  const val REG_LOGOUT_CONFIRM_TITLE = "确认退出登录"
  const val REG_LOGOUT_CONFIRM_OK = "确认退出登录"
  const val REG_MSG_REGISTERED = "已注册。换服务器或重新注册，请先「退出登录」。"
  const val REG_MSG_APPROVAL = "等待管理员审批。"
  const val REG_MSG_UNKNOWN = "状态读取失败，请刷新。"
  const val REG_MSG_CHOOSE = "选择一种方式注册本机。"
  const val REG_MSG_WAIT_LOGIN = "在浏览器登录后，回到本页。"
  const val REG_MSG_REGISTER_FAILED = "注册失败，请刷新状态后重试。"
  const val REG_MSG_REGISTER_REJECTED = "接入码无效或连不上服务器，请检查后重试。"
  const val REG_MSG_WAIT_CONNECT = "已注册，正在连接（请检查网络或稍候）。"
  const val REG_MSG_LOGOUT_OK = "已退出登录。"
  const val REG_MSG_LOGOUT_FAILED = "退出失败，请刷新状态后重试。"
  const val REG_MSG_SERVER_CHANGED = "服务器已变化，请刷新后重试。"
  const val REG_INVALID_SERVER = "请输入有效的 https 服务器地址"
  const val REG_EMPTY_KEY = "请输入接入码"
  const val REG_KEY_TOO_LONG = "接入码过长（最多 2048 字符）"
  const val REG_REQUEST_TOO_LARGE = "内容过长，请缩短服务器地址或接入码"
  const val REG_PROGRESS_REGISTER = "正在请求注册…"
  const val REG_PROGRESS_LOGOUT = "正在退出登录…"
  const val REG_SERVER_INPUT_LABEL = "服务器"
  const val REG_BROWSER_INTRO = "用浏览器登录账号并授权本机。"
  const val REG_BROWSER_STEPS = "点「浏览器注册」，登录完返回本页。"
  const val REG_BROWSER_BTN = "浏览器注册"
  const val REG_OPEN_LOGIN_LINK = "打开登录页"
  const val REG_RENEW_LOGIN_LINK = "重新获取登录链接"
  const val REG_LOGIN_HINT = "浏览器没自动打开时，点「打开登录页」。"
  const val REG_AUTHKEY_INTRO = "用服务器生成的接入码注册。"
  const val REG_AUTHKEY_STEPS = "填服务器和接入码，点「使用接入码注册」。"
  const val REG_AUTHKEY_FORMATS = "支持 tskey-auth-… 或 Headscale preauthkey，别用管理 API key。"
  const val REG_KEY_LABEL = "接入码"
  const val REG_KEY_PLACEHOLDER = "仅本次提交，不保存"
  const val REG_AUTHKEY_BTN = "使用接入码注册"
  const val REG_AUTHKEY_BTN_BUSY = "注册中…"
  const val REG_AUTHKEY_BTN_DONE = "已完成注册"
  const val REG_AUTHKEY_BTN_APPROVAL = "等待审批"
  const val REG_KEY_HINT_REGISTERED = "已注册。重新注册请先「退出登录」。"

  fun logoutRisk(server: String): String = "退出 $server 将立即断网并注销本机；临时节点可能被删除。"

  const val HELP_SECTION_VERSION = "版本信息"
  const val HELP_LABEL_KERNEL = "Tailscale 内核"

  // 自动升级
  const val UPDATE_CHECK = "检查更新"
  const val UPDATE_CHECKING = "正在检查更新…"
  const val UPDATE_UP_TO_DATE = "已是最新版本"
  const val UPDATE_INSTALL = "更新"
  const val UPDATE_DIALOG_TITLE = "发现新版本"
  const val UPDATE_INSTALL_NOW = "立即更新"
  const val UPDATE_LATER = "稍后再说"
  const val UPDATE_PERM_TITLE = "需要「安装未知应用」权限"
  const val UPDATE_PERM_TEXT = "请允许「安装未知应用」，授权后自动下载。"
  const val UPDATE_PERM_OPEN = "去设置"
  const val UPDATE_PERM_NOT_NOW = "暂不"
  const val UPDATE_DOWNLOADING = "正在下载"
  const val UPDATE_CANCEL = "取消"
  const val UPDATE_INSTALLING = "正在调起系统安装…"
  const val UPDATE_FAILED_TITLE = "升级失败"
  const val UPDATE_RETRY = "重试"

  fun updateAvailable(version: String): String = "发现新版本 $version"

  fun updateDownloading(received: Long, total: Long): String {
    val receivedText = formatMB(received)
    return if (total > 0) "$receivedText / ${formatMB(total)}" else receivedText
  }

  fun formatMB(bytes: Long): String = "%.1f MB".format(bytes / 1048576.0)
}
