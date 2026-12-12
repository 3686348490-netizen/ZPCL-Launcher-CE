/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.ui.pcl2.components

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.zalith.pcl.ui.pcl2.theme.PclTextStyle
import com.zalith.pcl.ui.pcl2.theme.pclPalette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/**
 * 内置字体文件浏览器（ZPCL CE 新增）。
 *
 * 取代系统 SAF「安全访问 / 最近 / 浏览」选择器 —— 那个界面在手机上层级深、不好浏览。
 * 这里用应用自己的 PCL 风格对话框，直接从本机文件系统列出：
 *   - 常用目录快捷入口（内部存储 / Download / DCIM / 根目录）
 *   - 当前目录下的子文件夹（可进入、可返回上一级）
 *   - 当前目录下的 .ttf / .otf / .ttc 字体文件（点一下即回调导入）
 *
 * 需要「所有文件访问」权限（工程已声明 MANAGE_EXTERNAL_STORAGE）：
 * 没有权限时 [listDir] 会拿到空列表，界面给出引导提示，不会崩。
 */
@Composable
fun PclFontFileBrowserDialog(
    onDismiss: () -> Unit,
    onPickFile: (path: String, name: String) -> Unit,
) {
    val context = LocalContext.current
    val p = pclPalette
    val externalRoot = remember { Environment.getExternalStorageDirectory() }
    var current by remember { mutableStateOf(externalRoot) }

    // 当前目录内容：文件夹在前、字体文件在后，各自按名字排序。
    val entries = remember(current) {
        val children = runCatching { current.listFiles() }.getOrNull().orEmpty()
        val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val fonts = children
            .filter { it.isFile && it.extension.lowercase() in FONT_EXTS }
            .sortedBy { it.name.lowercase() }
        dirs to fonts
    }
    val canBrowse = hasAllFilesAccessCompat()

    PclDialogContainer(onDismiss = onDismiss) { requestClose ->
        PclMsgFrame(
            title = "选择字体文件",
            buttons = {
                PclMsgButton(text = "返回上级", enabled = current.parentFile != null) {
                    current.parentFile?.let { current = it }
                }
                PclMsgButton(text = "取消", onClick = requestClose)
            },
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                // 当前路径
                Text(
                    text = current.absolutePath,
                    style = PclTextStyle.base(p).copy(fontSize = 11.sp, color = p.gray2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )

                if (!canBrowse) {
                    PclHint(
                        text = "没有「所有文件访问」权限，无法浏览本机文件。请到系统设置里给启动器开启该权限，或改用「从其他应用导入」。",
                        theme = PclHintTheme.Yellow,
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // 快捷目录（仅在外置根或更深路径显示，避免重复）
                ShortcutRow(current, externalRoot) { current = it }
                Spacer(Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .background(
                            p.cardBackground,
                            RoundedCornerShape(3.dp),
                        ),
                ) {
                    LazyColumn {
                        items(entries.first, key = { it.absolutePath }) { dir ->
                            BrowserRow(
                                name = dir.name,
                                info = "文件夹",
                                logo = PclIcons.openFolder,
                            ) {
                                current = dir
                            }
                        }
                        items(entries.second, key = { it.absolutePath }) { file ->
                            BrowserRow(
                                name = file.name,
                                info = "${file.length() / 1024} KB",
                                logo = PclIcons.selectAddExistFolder,
                            ) {
                                onPickFile(file.absolutePath, file.name)
                                requestClose()
                            }
                        }
                        if (entries.first.isEmpty() && entries.second.isEmpty()) {
                            item {
                                Text(
                                    text = "（此目录没有子文件夹或字体文件）",
                                    style = PclTextStyle.base(p).copy(color = p.gray3),
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "支持 .ttf / .otf / .ttc；点一下字体文件即可导入并应用。",
                    style = PclTextStyle.base(p).copy(fontSize = 11.sp, color = p.gray2),
                )
            }
        }
    }
}

@Composable
private fun ShortcutRow(current: File, root: File, onPick: (File) -> Unit) {
    val p = pclPalette
    val shortcuts = remember(root) {
        listOf(
            "内部存储" to root,
            "Download" to File(root, "Download"),
            "DCIM" to File(root, "DCIM"),
        ).filter { it.second.exists() }
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        shortcuts.forEach { (label, dir) ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(
                        if (current.absolutePath == dir.absolutePath) p.color6 else p.halfWhite,
                        RoundedCornerShape(3.dp),
                    )
                    .clickable { onPick(dir) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = PclTextStyle.base(p).copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
        }
    }
}

@Composable
private fun BrowserRow(
    name: String,
    info: String,
    logo: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val p = pclPalette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = logo,
            contentDescription = null,
            tint = p.color3,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = name,
            style = PclTextStyle.base(p),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = info,
            style = PclTextStyle.base(p).copy(fontSize = 11.sp, color = p.gray3),
            maxLines = 1,
        )
    }
}

private val FONT_EXTS = setOf("ttf", "otf", "ttc")

private fun hasAllFilesAccessCompat(): Boolean =
    android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
        android.os.Environment.isExternalStorageManager()
