/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.ui.pcl2

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zalith.pcl.game.account.Account
import com.zalith.pcl.game.account.AccountsManager
import com.zalith.pcl.game.account.isAuthServerAccount
import com.zalith.pcl.game.account.isMicrosoftAccount
import com.zalith.pcl.ui.pcl2.components.PclColorState
import com.zalith.pcl.ui.pcl2.components.PclDialogContainer
import com.zalith.pcl.ui.pcl2.components.PclHintTheme
import com.zalith.pcl.ui.pcl2.components.PclMsgButton
import com.zalith.pcl.ui.pcl2.components.PclMsgFrame
import com.zalith.pcl.ui.pcl2.components.PclMsgInputDialog
import com.zalith.pcl.ui.pcl2.components.PclSelectDialog
import com.zalith.pcl.ui.pcl2.components.PclTextBox
import com.zalith.pcl.ui.pcl2.data.LocalPclRuntime
import com.zalith.pcl.ui.pcl2.theme.PclTextStyle
import com.zalith.pcl.ui.pcl2.theme.pclPalette

/**
 * 「档案分享」弹窗的开关。启动页档案管理区那枚分享球点一下就 [show]。
 *
 * 两页：
 *   · 导出：把本机全部档案的「玩家名 / 验证类型」拼成一段可复制、可系统分享的分享码；
 *   · 导入：粘贴别人给的分享码，按里面的玩家名创建离线档案。
 * 说明：分享码只携带非敏感的展示信息（玩家名 + 验证类型），不含 accessToken 等凭据；
 * 因此导入进来的是**离线档案**，这是有意的安全设计。
 */
object PclProfileShareDialog {
    var open by mutableStateOf(false)
        private set

    fun show() { open = true }
    fun hide() { open = false }
}

/** 档案验证类型的中文展示名。 */
private fun shareAccountTypeName(acc: Account): String = when {
    acc.isMicrosoftAccount() -> "正版"
    acc.isAuthServerAccount() -> (acc.accountType ?: "第三方").let {
        if (it.equals("LittleSkin", ignoreCase = true)) "LittleSkin" else it
    }
    else -> "离线"
}

/** 生成分享码文本：每行「验证类型|玩家名」，首行带一个版本头。 */
private fun buildProfileShareCode(accounts: List<Account>): String = buildString {
    append("ZPCL档案分享码 v1\n")
    accounts.forEach { acc ->
        val name = acc.username.replace("|", "").replace("\n", "").trim()
        if (name.isNotEmpty()) append("${shareAccountTypeName(acc)}|$name\n")
    }
}

/** 解析分享码，取出其中的玩家名（去重、去空、去掉版本头）。 */
private fun parseProfileShareNames(code: String): List<String> = code
    .lineSequence()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("ZPCL档案分享码") }
    .map { line ->
        val parts = line.split("|", limit = 2)
        (if (parts.size >= 2) parts[1] else parts[0]).trim()
    }
    .filter { it.isNotEmpty() }
    .distinct()
    .toList()

/** 调起系统分享面板，把文本发出去。 */
private fun systemShareText(context: Context, text: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            Intent.createChooser(intent, "分享档案").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** 弹窗的三态：选导出/导入 → 导出页 → 导入页。 */
private enum class ShareStep { Choose, Export, Import }

/**
 * 档案分享弹窗宿主：挂在窗体最外层（见 PclShell 里的挂载点）。
 *
 * 第一步先弹「导出 / 导入」二选一；选导出展示分享码并给复制/系统分享，
 * 选导入则粘贴分享码并按名字创建离线档案。
 */
@Composable
fun PclProfileShareDialogHost() {
    if (!PclProfileShareDialog.open) return

    val runtime = LocalPclRuntime.current
    val context = LocalContext.current
    val accounts by AccountsManager.accountsFlow.collectAsState()
    val p = pclPalette

    var step by remember { mutableStateOf(ShareStep.Choose) }
    // 导出页的分享码（进入时按当前账户快照生成一次）。
    var shareCode by remember { mutableStateOf("") }
    // 导入页输入框。
    var importCode by remember { mutableStateOf("") }

    fun closeAll() {
        step = ShareStep.Choose
        importCode = ""
        PclProfileShareDialog.hide()
    }

    // ---- 第一步：导出 / 导入 二选一 ----
    if (step == ShareStep.Choose) {
        PclSelectDialog(
            title = "档案分享",
            options = listOf("export" to "导出档案", "import" to "导入档案"),
            current = null,
            onSelect = { id ->
                when (id) {
                    "import" -> step = ShareStep.Import
                    else -> {
                        shareCode = buildProfileShareCode(accounts)
                        step = ShareStep.Export
                    }
                }
            },
            onDismiss = { closeAll() },
        )
        return
    }

    // ---- 导出页：展示分享码 + 复制 / 系统分享 ----
    if (step == ShareStep.Export) {
        PclDialogContainer(onDismiss = { closeAll() }) { requestClose ->
            PclMsgFrame(
                title = "导出档案",
                buttons = {
                    PclMsgButton(text = "关闭") { closeAll() }
                    PclMsgButton(text = "系统分享") { systemShareText(context, shareCode) }
                    PclMsgButton(text = "复制分享码", colorState = PclColorState.Highlight) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("档案分享码", shareCode),
                        )
                        PclHintHost.push("分享码已复制到剪贴板", PclHintTheme.Green)
                    }
                },
            ) {
                Text(
                    text = "把下面的分享码发给好友，对方在「导入档案」里粘贴即可创建同名离线档案。",
                    style = PclTextStyle.base(p),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
                PclTextBox(
                    value = shareCode,
                    onValueChange = {},
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                )
            }
        }
        return
    }

    // ---- 导入页：粘贴分享码 → 按玩家名创建离线档案 ----
    if (step == ShareStep.Import) {
        PclMsgInputDialog(
            title = "导入档案",
            lines = listOf(
                "粘贴好友发来的档案分享码，按其中的玩家名创建离线档案。",
                "正版 / 第三方档案的登录凭据不会随分享码传递，导入后均为离线档案。",
            ),
            value = importCode,
            hint = "在此粘贴分享码",
            onValueChange = { importCode = it },
            buttons = { requestClose ->
                PclMsgButton(text = "取消") { closeAll() }
                PclMsgButton(text = "导入", colorState = PclColorState.Highlight) {
                    val names = parseProfileShareNames(importCode)
                    if (names.isEmpty()) {
                        PclHintHost.push("分享码里没有可导入的玩家名", PclHintTheme.Red)
                    } else {
                        names.forEach { runtime.createLocalAccount(it) }
                        PclHintHost.push("已导入 ${names.size} 个档案", PclHintTheme.Green)
                        PclAccountPanelState.showAvatar()
                    }
                    closeAll()
                }
            },
            onDismiss = { closeAll() },
        )
    }
}
