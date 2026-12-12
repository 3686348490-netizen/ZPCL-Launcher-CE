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
 * 主页「登录方式」的全局偏好 —— 让用户在主页就能选第三方登录，
 * 而不必去每个版本的「版本设置 → 服务器 → 登录方式」里单独调整。
 *
 * 为什么要单独存一份：
 *   · 上游把登录方式绑在每个版本配置上（VersionConfig.loginType），换一个版本
 *     就是另一套设置，第三方服务器也要重填 —— 也就是「不支持跨版本迁移」。
 *   · 这里把「主页选哪种登录方式」和「第三方登录用哪台认证服务器」提到全局，
 *     所有版本共用。登录成功后账户本来就存在全局 AccountsManager 里，两边一合，
 *     第三方账户就能在任意版本直接启动。
 *
 * [HomeLoginMode.FollowVersion] 是默认值：完全保留上游行为（听版本设置），
 * 这样老用户升级后界面与启动逻辑都不变；只有用户主动在主页点了胶囊，才切到
 * 对应的显式模式并落盘。
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.zalith.pcl.ui.pcl2.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zalith.pcl.setting.launcherMMKV

/** 主页登录方式。[FollowVersion] 表示把决定权交回版本设置（默认，兼容旧行为）。 */
enum class HomeLoginMode {
    FollowVersion,
    Microsoft,
    Offline,
    Auth,
}

/**
 * 主页登录方式的全局偏好 + 全局第三方服务器地址。
 *
 * 不涉及密码（凭据仍归 [PclAuthLoginSettings] 按 baseUrl 分别保存），这里只存
 * 「用哪种方式」和「用哪台服务器」，所以和 [PclLoginSettings] 一样落在 MMKV。
 */
object PclHomeLoginSettings {
    private const val KEY_MODE = "pcl2.home.login.mode"
    private const val KEY_AUTH_BASE = "pcl2.home.login.authBase"
    private const val KEY_AUTH_NAME = "pcl2.home.login.authName"
    private const val KEY_AUTH_REGISTER = "pcl2.home.login.authRegister"

    /** 用户登录方式偏好。 */
    var mode by mutableStateOf(HomeLoginMode.FollowVersion)
        private set

    /** 主页第三方登录使用的认证服务器地址（已归一化）。 */
    var authBaseUrl by mutableStateOf("")
        private set

    /** 认证服务器显示名。 */
    var authServerName by mutableStateOf("")
        private set

    /** 认证服务器注册页，可空。 */
    var authRegisterUrl by mutableStateOf("")
        private set

    fun load(context: Context) {
        val mmkv = launcherMMKV()
        val rawMode = mmkv.decodeString(KEY_MODE, HomeLoginMode.FollowVersion.name)
        mode = runCatching { HomeLoginMode.valueOf(rawMode ?: HomeLoginMode.FollowVersion.name) }
            .getOrDefault(HomeLoginMode.FollowVersion)
        authBaseUrl = mmkv.decodeString(KEY_AUTH_BASE, "").orEmpty()
        authServerName = mmkv.decodeString(KEY_AUTH_NAME, "").orEmpty()
        authRegisterUrl = mmkv.decodeString(KEY_AUTH_REGISTER, "").orEmpty()
    }

    fun setMode(context: Context, value: HomeLoginMode) {
        mode = value
        launcherMMKV().encode(KEY_MODE, value.name)
    }

    fun setAuthServer(context: Context, baseUrl: String, name: String, registerUrl: String) {
        authBaseUrl = baseUrl
        authServerName = name
        authRegisterUrl = registerUrl
        launcherMMKV().encode(KEY_AUTH_BASE, baseUrl)
        launcherMMKV().encode(KEY_AUTH_NAME, name)
        launcherMMKV().encode(KEY_AUTH_REGISTER, registerUrl)
    }
}
