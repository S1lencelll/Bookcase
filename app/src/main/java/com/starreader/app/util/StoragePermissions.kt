package com.starreader.app.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 存储权限判定与申请。
 *
 * 两个完全独立的通道：
 * 1. **SAF 选文件不需要任何权限** —— `ActivityResultContracts.OpenDocument` 走系统文档选择器，
 *    拿到的是可长期使用的 content Uri，直接 `contentResolver.openInputStream()` 即可。
 * 2. **主动扫描目录需要读外部存储** —— Android 11+ 只能申请 `MANAGE_EXTERNAL_STORAGE`，
 *    Android 8~10 用 `READ_EXTERNAL_STORAGE` 运行时权限。
 */
object StoragePermissions {

    /** 是否已具备扫描外部存储的能力 */
    fun canScan(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            isAllFilesGranted()
        } else {
            legacyReadGranted(context)
        }
    }

    /** Android 11+：所有文件访问权限 */
    fun isAllFilesGranted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        return runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    }

    /** Android 8~10：旧的读外部存储权限 */
    fun legacyReadGranted(context: Context): Boolean {
        val result = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        return result == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 跳转「所有文件访问权限」设置页。
     * 部分魔改 ROM 不支持带包名的 action，捕获异常后退化为全局列表页。
     */
    fun openAllFilesSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false

        val appIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(appIntent)
            true
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
