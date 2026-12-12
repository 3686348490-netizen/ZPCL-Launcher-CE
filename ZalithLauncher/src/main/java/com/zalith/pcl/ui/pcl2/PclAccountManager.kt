/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

/*
 * Zalith Launcher 2 — PCL2 UI port
 *
 * 全局账号管理面板（PCL CE 风格的「账户管理」）。
 *
 * 从启动页左下的账户头像 / 昵称点开，弹出一个双栏主从面板：
 *   · 左栏：账户分类（全部 / 正版 / 离线 / 外置），可一键筛选；
 *   · 右栏：该分类下的账户列表，每条带皮肤头像、名字、类型标记，
 *     点击即切换为当前账户，行尾可删除；底部有「添加正版 / 添加离线」。
 *
 * 之所以做成全局挂载（[PclAccountManagerHost] 挂在窗体最外层，见 PclShell）：
 * 账户切换会影响启动页、下载页等多个地方，属于全局状态；面板本身用 Compose
 * 的 Dialog 浮在最上，无论用户当前在哪个版块都能打开和管理。
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.zalith.pcl.ui.pcl2

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zalith.pcl.game.account.Account
import com.zalith.pcl.game.account.AccountsManager
import com.zalith.pcl.game.account.auth_server.data.AuthServer
import com.zalith.pcl.game.account.isAuthServerAccount
import com.zalith.pcl.game.account.isLocalAccount
import com.zalith.pcl.game.account.isMicrosoftAccount
import com.zalith.pcl.game.account.wardrobe.SkinModelType
import com.zalith.pcl.ui.pcl2.data.LITTLESKIN_AUTH_SERVER
import com.zalith.pcl.ui.pcl2.data.LITTLESKIN_REGISTER_URL
import com.zalith.pcl.ui.pcl2.data.LITTLESKIN_SERVER_NAME
import com.zalith.pcl.ui.pcl2.data.LocalPclRuntime
import com.zalith.pcl.ui.pcl2.data.normalizeAuthServerUrl
import com.zalith.pcl.ui.pcl2.components.PclButton
import com.zalith.pcl.ui.pcl2.components.PclColorState
import com.zalith.pcl.ui.pcl2.components.PclDialogContainer
import com.zalith.pcl.ui.pcl2.components.PclIcons
import com.zalith.pcl.ui.pcl2.components.PclIconButton
import com.zalith.pcl.ui.pcl2.components.PclInputDialog
import com.zalith.pcl.ui.pcl2.components.PclListItem
import com.zalith.pcl.ui.pcl2.components.PclListItemType
import com.zalith.pcl.ui.pcl2.components.PclMsgFrame
import com.zalith.pcl.ui.pcl2.components.PclMsgInputDialog
import com.zalith.pcl.ui.pcl2.components.PclMsgButton
import com.zalith.pcl.ui.pcl2.components.PclSelectDialog
import com.zalith.pcl.ui.pcl2.theme.LocalPclPalette
import com.zalith.pcl.ui.pcl2.theme.PclTextStyle
import com.zalith.pcl.ui.pcl2.theme.pclPalette
import kotlinx.coroutines.launch

/**
 * 全局账号管理面板的开关。
 *
 * 只是一个布尔量：[PclAccountManagerHost] 订阅它决定弹窗在不在。
 * 任何地方（启动页账户条、标题栏、工具页）都能 [open] 把面板调出来。
 */
object PclAccountManager {
    var open by mutableStateOf(false)
        private set

    fun show() { open = true }
    fun hide() { open = false }
}

/** 左栏的账户分类。 */
private enum class AccountTab(val label: String) {
    All("全部账户"),
    Microsoft("正版账户"),
    Offline("离线账户"),
    Auth("外置账户"),
}

/**
 * 挂在窗体最外层的全局账号管理面板。
 *
 * 双栏主从：左窄栏分类导航 + 右宽栏账户列表 / 添加操作。
 * 关掉面板只改一个布尔量，账户切换、删除都走 [AccountsManager]，与其他入口一致。
 */
@Composable
fun PclAccountManagerHost() {
    if (!PclAccountManager.open) return

    val basePalette = pclPalette
    // 【ZPCL CE】账号管理弹窗适配深色：标题栏/选中项/账户卡片用 color8、左栏用 color7，
    // 这两个在深色板里没被反转、仍是近白浅色，导致深色界面里弹出一块白窗、近白字看不清。
    // 这里只在本弹窗内把两者改成深灰（比窗口底 #1F2632 亮一档），不动全局色板、不影响别的页。
    val p = if (basePalette.isDark) basePalette.copy(
        color7 = Color(0xFF1E2533),
        color8 = Color(0xFF2A3343),
    ) else basePalette
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current

    val accounts by AccountsManager.accountsFlow.collectAsState()
    val currentAccount by AccountsManager.currentAccountFlow.collectAsState()

    var tab by remember { mutableStateOf(AccountTab.All) }
    // 「添加离线账户」输入框
    var addOffline by remember { mutableStateOf(false) }
    var offlineName by remember { mutableStateOf("") }
    // 「添加第三方账户」：先选认证服务器，再走 signInToAuthServer 登录
    var addAuth by remember { mutableStateOf(false) }
    var manualServer by remember { mutableStateOf(false) }
    val savedServers by AccountsManager.authServersFlow.collectAsState()

    CompositionLocalProvider(LocalPclPalette provides p) {
    PclDialogContainer(onDismiss = { PclAccountManager.hide() }) { requestClose ->
        Box(
            modifier = Modifier
                .widthIn(min = 620.dp, max = 900.dp)
                .heightIn(min = 420.dp, max = 620.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.white)
                .shadow(elevation = 12.dp, shape = RoundedCornerShape(8.dp)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // ---- 标题栏 ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(p.color8)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = PclIcons.personFill,
                        contentDescription = null,
                        tint = p.color1,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "账号管理",
                        style = PclTextStyle.base(p).copy(fontSize = 16.sp),
                        color = p.color1,
                    )
                    Spacer(Modifier.weight(1f))
                    PclIconButton(
                        logo = PclIcons.close,
                        size = 28.dp,
                        contentDescription = "关闭",
                        onClick = requestClose,
                    )
                }

                // ---- 双栏主体 ----
                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    // 左栏：分类导航
                    Column(
                        modifier = Modifier
                            .width(160.dp)
                            .fillMaxHeight()
                            .background(p.color7)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 10.dp),
                    ) {
                        AccountTab.entries.forEach { item ->
                            val selected = tab == item
                            val count = when (item) {
                                AccountTab.All -> accounts.size
                                AccountTab.Microsoft -> accounts.count { it.isMicrosoftAccount() }
                                AccountTab.Offline -> accounts.count { it.isLocalAccount() }
                                AccountTab.Auth -> accounts.count { it.isAuthServerAccount() }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .background(if (selected) p.color8 else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { tab = item }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.label,
                                    style = PclTextStyle.base(p),
                                    color = if (selected) p.color1 else p.color3,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = count.toString(),
                                    style = PclTextStyle.base(p).copy(fontSize = 11.sp),
                                    color = p.gray3,
                                )
                            }
                        }
                    }

                    // 右栏：账户列表
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val visible = remember(tab, accounts) {
                            when (tab) {
                                AccountTab.All -> accounts
                                AccountTab.Microsoft -> accounts.filter { it.isMicrosoftAccount() }
                                AccountTab.Offline -> accounts.filter { it.isLocalAccount() }
                                AccountTab.Auth -> accounts.filter { it.isAuthServerAccount() }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(visible.size) { index ->
                                val account = visible[index]
                                val isCurrent = currentAccount?.uniqueUUID == account.uniqueUUID
                                AccountRow(
                                    account = account,
                                    current = isCurrent,
                                    onClick = { runtime.switchAccount(account) },
                                    onDelete = {
                                        PclDialogHost.showConfirm(
                                            title = "删除档案确认",
                                            content = "你正在选择删除此档案，该操作无法撤销。确定继续？",
                                            danger = true,
                                            confirmText = "删除",
                                            onConfirm = { AccountsManager.deleteAccount(account) },
                                        )
                                    },
                                )
                            }
                        }

                        if (visible.isEmpty()) {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "这里还没有账户，点下面的按钮添加一个吧。",
                                    style = PclTextStyle.base(p),
                                    color = p.gray2,
                                )
                            }
                        }

                        // ---- 底部：添加账户 ----
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PclButton(
                                text = "添加正版账户",
                                colorState = PclColorState.Highlight,
                                modifier = Modifier.weight(1f),
                                onClick = { startMicrosoftLogin(runtime, context) },
                            )
                            PclButton(
                                text = "添加离线账户",
                                modifier = Modifier.weight(1f),
                                onClick = { addOffline = true },
                            )
                            PclButton(
                                text = "添加第三方账户",
                                modifier = Modifier.weight(1f),
                                onClick = { addAuth = true },
                            )
                        }
                    }
                }
            }
        }
    }
    }

    // ---- 添加离线账户输入框 ----
    if (addOffline) {
        PclMsgInputDialog(
            title = "添加离线账户",
            lines = listOf("输入玩家名，创建一个离线账户。", "离线账户无需联网验证，可随时切换。"),
            value = offlineName,
            hint = "玩家名",
            onValueChange = { offlineName = it },
            buttons = { requestClose ->
                PclMsgButton(text = "添加", colorState = PclColorState.Highlight) {
                    val name = offlineName.trim()
                    if (name.isNotEmpty()) {
                        runtime.createLocalAccount(name)
                        // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                        PclAccountPanelState.showAvatar()
                    }
                    offlineName = ""
                    requestClose()
                }
                PclMsgButton(text = "取消") {
                    offlineName = ""
                    requestClose()
                }
            },
            onDismiss = { addOffline = false },
        )
    }

    // ---- 添加第三方账户：选认证服务器 → 当场登录 ----
    if (addAuth && !manualServer) {
        val serverOptions = buildList {
            add(LITTLESKIN_AUTH_SERVER to LITTLESKIN_SERVER_NAME + "（预设）")
            savedServers.forEach { server ->
                add(server.baseUrl to server.serverName.ifBlank { server.baseUrl })
            }
            add("__manual__" to "手动输入服务器地址…")
        }
        PclSelectDialog(
            title = "选择认证服务器",
            options = serverOptions,
            current = null,
            onSelect = { id ->
                when (id) {
                    "__manual__" -> manualServer = true
                    LITTLESKIN_AUTH_SERVER -> {
                        addAuth = false
                        PclAccountManager.hide()
                        runtime.signInToAuthServer(LITTLESKIN_SERVER_NAME, LITTLESKIN_AUTH_SERVER, LITTLESKIN_REGISTER_URL)
                    }
                    else -> {
                        val server = savedServers.firstOrNull { it.baseUrl == id }
                        addAuth = false
                        PclAccountManager.hide()
                        runtime.signInToAuthServer(
                            server?.serverName?.ifBlank { id } ?: id,
                            id,
                            server?.register.orEmpty(),
                        )
                    }
                }
            },
            onDismiss = { addAuth = false },
        )
    }

    if (manualServer) {
        PclInputDialog(
            title = "认证服务器地址",
            label = "填写认证服务器的 Yggdrasil API 地址，例如：\nhttps://littleskin.cn/api/yggdrasil",
            initial = "https://",
            confirmText = "使用",
            onConfirm = { raw ->
                val normalized = normalizeAuthServerUrl(raw)
                manualServer = false
                addAuth = false
                if (normalized.isNotBlank()) {
                    PclAccountManager.hide()
                    runtime.signInToAuthServer("第三方登录", normalized, "")
                }
            },
            onDismiss = { manualServer = false },
        )
    }

}

/**
 * 启动页账户区入口条：当前账户的头像 + 昵称 + 「管理」提示，点一下打开全局账号管理面板。
 *
 * 放在启动页登录面板顶部 —— 对应 PCL CE 里「点当前账户头像/昵称进入账号管理」的交互。
 */
@Composable
fun PclAccountEntry(
    account: Account?,
    modifier: Modifier = Modifier,
) {
    val p = pclPalette
    // PCL CE 启动页：当前账户一张大卡片，居中大头像 + 名字 + 类型，点一下打开账号面板。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.color8)
            .clickable { PclAccountManager.show() }
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PclSkinAvatar(account = account, size = 72.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = account?.username ?: "未登录账户",
            style = PclTextStyle.base(p).copy(fontSize = 17.sp),
            color = p.color1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = account?.let { accountTypeName(it) } ?: "点击添加账户",
            style = PclTextStyle.base(p).copy(fontSize = 11.sp),
            color = p.gray2,
            maxLines = 1,
        )
    }
}

/** 一行账户：头像 + 名字 + 类型 + 当前标记 + 删除按钮。 */
@Composable
private fun AccountRow(
    account: Account,
    current: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = pclPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (current) p.color8 else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountAvatar(account = account, size = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.username,
                    style = PclTextStyle.base(p).copy(fontSize = 14.sp),
                    color = p.color1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (current) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(p.color8)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(text = "当前", style = PclTextStyle.base(p).copy(fontSize = 10.sp), color = p.color1)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = accountTypeName(account),
                style = PclTextStyle.base(p).copy(fontSize = 11.sp),
                color = p.gray2,
                maxLines = 1,
            )
        }
        PclIconButton(
            logo = PclIcons.delete,
            size = 28.dp,
            logoSize = 14.dp,
            contentDescription = "删除账户",
            onClick = onDelete,
        )
    }
}

/** 账户类型文案（不依赖 Compose resources，供面板与主页直接用）。 */
internal fun accountTypeName(account: Account): String = when {
    account.isMicrosoftAccount() -> "正版账户"
    account.isAuthServerAccount() -> "第三方验证 / ${account.accountType ?: "外置账户"}"
    else -> "离线账户"
}

/**
 * 账户头像：优先用账户自己的皮肤文件，否则按 UUID 奇偶挑一张默认皮肤。
 * 裁剪几何与启动页的 [PclSkinAvatar] 完全一致（复用同一组 internal 函数）。
 */
@Composable
private fun AccountAvatar(account: Account, size: androidx.compose.ui.unit.Dp) {
    val p = pclPalette
    val context = LocalContext.current
    val density = LocalDensity.current

    val bitmap = remember(account, size, density) {
        val pixelSize = with(density) { (size * PCL_SKIN_FACE_RATIO).roundToPx() }
        fun fromFile(path: String): Bitmap? = runCatching {
            BitmapFactory.decodeFile(path)?.let { cropSkinHead(it, pixelSize) }
        }.getOrNull()
        fun fromAsset(asset: String): Bitmap? = runCatching {
            context.assets.open(asset).use { BitmapFactory.decodeStream(it) }
                ?.let { cropSkinHead(it, pixelSize) }
        }.getOrNull()

        val skinFile = account.getSkinFile()
        (skinFile?.takeIf { it.exists() }?.let { fromFile(it.absolutePath) }) ?: run {
            val model = account.skinModelType?.takeIf { it != SkinModelType.NONE }
                ?: pclDefaultSkinModel(account.profileId)
            fromAsset(if (model == SkinModelType.ALEX) PCL_SKIN_ALEX else PCL_SKIN_STEVE)
        }
    }

    Box(
        // 账号头像保持 ZPCL 原版：纯头像，不加蓝色阴影 / 半透明蓝底外框
        modifier = Modifier
            .size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size * PCL_SKIN_FACE_RATIO))
        } else {
            Text(text = "?", style = PclTextStyle.base(p).copy(fontSize = 16.sp), color = p.color4)
        }
    }
}

// ============================================================================
//  新建档案（PCL CE 风格「新建档案 - 选择验证类型」）
// ============================================================================

/**
 * 「新建档案」对话框的开关：启动页账号区那枚 ⊕ 按钮点一下就 [show]。
 *
 * 对应 PCL CE 原版 `PageLogin`/`MyMsgSelect`：先选验证类型（离线 / 正版 / 第三方），
 * 再走各自的新建流程。做成全局对象是为了让启动页左栏和账号管理面板都能调起。
 */
object PclNewProfileDialog {
    var open by mutableStateOf(false)
        private set

    fun show() { open = true }
    fun hide() { open = false }
}

/** 验证方式三选一（对应图 2 的单选项）。 */
private enum class NewVerifyType(val label: String) {
    Offline("离线验证"),
    Microsoft("正版验证"),
    ThirdParty("第三方验证"),
}

/**
 * 新建档案对话框宿主：挂在窗体最外层（见 [PclAccountManagerHost] 旁边）。
 *
 * 具体地：
 *   · 第一步弹「新建档案 - 选择验证类型」，三个单选项 + 继续/取消；
 *   · 离线验证 → 输入玩家名 → [PclRuntime.createLocalAccount]；
 *   · 正版验证 → 走微软设备码登录 [startMicrosoftLogin]；
 *   · 第三方验证 → 选认证服务器 → [PclRuntime.signInToAuthServer]。
 */
@Composable
fun PclNewProfileDialogHost() {
    if (!PclNewProfileDialog.open) return

    val runtime = LocalPclRuntime.current
    val context = LocalContext.current

    var verifyType by remember { mutableStateOf(NewVerifyType.Offline) }
    // 离线验证：输入玩家名
    var askOfflineName by remember { mutableStateOf(false) }
    var offlineName by remember { mutableStateOf("") }
    // 第三方验证：选认证服务器
    var chooseServer by remember { mutableStateOf(false) }
    var manualServer by remember { mutableStateOf(false) }
    val savedServers by AccountsManager.authServersFlow.collectAsState()

    fun closeAll() {
        askOfflineName = false
        offlineName = ""
        chooseServer = false
        manualServer = false
        PclNewProfileDialog.hide()
    }

    // ---- 第一步：选择验证类型（图 2）----
    if (!askOfflineName && !chooseServer && !manualServer) {
        PclDialogContainer(onDismiss = { closeAll() }) { requestClose ->
            PclMsgFrame(
                title = "新建档案 - 选择验证类型",
                buttons = {
                    PclMsgButton(text = "取消", onClick = requestClose)
                    PclMsgButton(text = "继续", colorState = PclColorState.Highlight) {
                        when (verifyType) {
                            NewVerifyType.Offline -> askOfflineName = true
                            NewVerifyType.Microsoft -> {
                                requestClose()
                                // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                                PclAccountPanelState.showAvatar()
                                startMicrosoftLogin(runtime, context)
                            }
                            NewVerifyType.ThirdParty -> chooseServer = true
                        }
                    }
                },
            ) {
                NewVerifyType.entries.forEach { type ->
                    PclListItem(
                        title = type.label,
                        type = PclListItemType.RadioBox,
                        checked = verifyType == type,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { verifyType = type },
                    )
                }
            }
        }
    }

    // ---- 离线验证：输入玩家名 ----
    if (askOfflineName) {
        PclMsgInputDialog(
            title = "新建离线档案",
            lines = listOf("输入玩家名，创建一个离线档案。", "离线档案无需联网验证，可随时切换。"),
            value = offlineName,
            hint = "玩家名",
            onValueChange = { offlineName = it },
            buttons = { requestClose ->
                PclMsgButton(text = "取消") {
                    offlineName = ""
                    closeAll()
                }
                PclMsgButton(text = "创建", colorState = PclColorState.Highlight) {
                    val name = offlineName.trim()
                    if (name.isNotEmpty()) {
                        runtime.createLocalAccount(name)
                        // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                        PclAccountPanelState.showAvatar()
                    }
                    closeAll()
                }
            },
            onDismiss = { closeAll() },
        )
    }

    // ---- 第三方验证：选认证服务器 ----
    if (chooseServer && !manualServer) {
        val serverOptions = buildList {
            add(LITTLESKIN_AUTH_SERVER to LITTLESKIN_SERVER_NAME + "（预设）")
            savedServers.forEach { server ->
                add(server.baseUrl to server.serverName.ifBlank { server.baseUrl })
            }
            add("__manual__" to "手动输入服务器地址…")
        }
        PclSelectDialog(
            title = "选择认证服务器",
            options = serverOptions,
            current = null,
            onSelect = { id ->
                when (id) {
                    "__manual__" -> manualServer = true
                    LITTLESKIN_AUTH_SERVER -> {
                        closeAll()
                        // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                        PclAccountPanelState.showAvatar()
                        runtime.signInToAuthServer(LITTLESKIN_SERVER_NAME, LITTLESKIN_AUTH_SERVER, LITTLESKIN_REGISTER_URL)
                    }
                    else -> {
                        val server = savedServers.firstOrNull { it.baseUrl == id }
                        closeAll()
                        // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                        PclAccountPanelState.showAvatar()
                        runtime.signInToAuthServer(
                            server?.serverName?.ifBlank { id } ?: id,
                            id,
                            server?.register.orEmpty(),
                        )
                    }
                }
            },
            onDismiss = { closeAll() },
        )
    }

    // ---- 第三方验证：手动输入服务器地址 ----
    if (manualServer) {
        PclInputDialog(
            title = "认证服务器地址",
            label = "填写认证服务器的 Yggdrasil API 地址，例如：\nhttps://littleskin.cn/api/yggdrasil",
            initial = "https://",
            confirmText = "使用",
            onConfirm = { raw ->
                val normalized = normalizeAuthServerUrl(raw)
                closeAll()
                if (normalized.isNotBlank()) {
                    // 【ZPCL CE】档案创建后进入大头像居中的账户面板
                    PclAccountPanelState.showAvatar()
                    runtime.signInToAuthServer("第三方登录", normalized, "")
                }
            },
            onDismiss = { closeAll() },
        )
    }
}
