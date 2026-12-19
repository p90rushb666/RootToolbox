package dev.mochi.rootbox.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Android 13+ 是否已授予通知权限；低版本默认允许（无需运行时申请）。 */
fun canPostNotifications(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
