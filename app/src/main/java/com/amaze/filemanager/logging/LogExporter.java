/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of Amaze File Manager.
 *
 * Amaze File Manager is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.logging;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

import com.amaze.filemanager.BuildConfig;
import com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

import androidx.preference.PreferenceManager;

/** Builds the metadata block placed at the top of every exported log file. */
public final class LogExporter {
  private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
  private static final String SUI_PACKAGE = "rikka.sui";

  private LogExporter() {}

  public static String buildHeader(Context context, boolean redactPaths) {
    boolean chinese = isChineseLocale(context);
    StringBuilder sb = new StringBuilder();
    sb.append(chinese ? "===== NekoFiles 日志导出 =====" : "===== NekoFiles Log Export =====")
        .append('\n');
    sb.append(chinese ? "导出时间: " : "Exported at: ")
        .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()))
        .append('\n');
    sb.append(chinese ? "设备: " : "Device: ")
        .append(Build.MANUFACTURER)
        .append(" / ")
        .append(Build.BRAND)
        .append(" / ")
        .append(Build.MODEL)
        .append('\n');
    sb.append(chinese ? "Android 版本: " : "Android: ")
        .append(Build.VERSION.RELEASE)
        .append(" (SDK ")
        .append(Build.VERSION.SDK_INT)
        .append(")\n");
    sb.append("ABI: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
    sb.append(chinese ? "应用: " : "App: ")
        .append(BuildConfig.VERSION_NAME)
        .append(" (")
        .append(BuildConfig.VERSION_CODE)
        .append(") [")
        .append(BuildConfig.FLAVOR)
        .append("/")
        .append(BuildConfig.BUILD_TYPE)
        .append("]\n");
    sb.append(chinese ? "包名: " : "Package: ").append(context.getPackageName()).append('\n');
    sb.append(chinese ? "本次导出敏感路径脱敏: " : "Paths redacted in this export: ")
        .append(redactPaths ? (chinese ? "开" : "on") : (chinese ? "关" : "off"))
        .append('\n');
    sb.append(
            chinese
                ? "日志上限: 单文件 5 MB，保留 2 个轮转备份"
                : "Log limit: 5 MB per file, 2 rotated backups")
        .append('\n');
    sb.append(chinese ? "特权状态:\n" : "Privilege status:\n");
    sb.append("  Shizuku: ")
        .append(describePackage(context, SHIZUKU_PACKAGE, "Shizuku", chinese))
        .append('\n');
    sb.append("  Sui: ")
        .append(describePackage(context, SUI_PACKAGE, "Sui", chinese))
        .append('\n');
    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
    boolean rootMode = prefs.getBoolean(PreferencesConstants.PREFERENCE_ROOTMODE, false);
    boolean suBinary = hasSuBinary();
    if (chinese) {
      sb.append("  Root: Root 模式=")
          .append(rootMode ? "开" : "关")
          .append(", su 可执行文件=")
          .append(suBinary ? "检测到" : "未检测到")
          .append('\n');
      sb.append("  统一特权层: ")
          .append(
              com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager.describeForLog(
                  true))
          .append('\n');
    } else {
      sb.append("  Root: rootmode=")
          .append(rootMode ? "on" : "off")
          .append(", su binary=")
          .append(suBinary ? "found" : "not found")
          .append('\n');
      sb.append("  Privileged layer: ")
          .append(
              com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager.describeForLog(
                  false))
          .append('\n');
    }
    sb.append("================================\n\n");
    return sb.toString();
  }

  private static boolean isChineseLocale(Context context) {
    try {
      java.util.Locale locale = context.getResources().getConfiguration().getLocales().get(0);
      return locale != null && "zh".equalsIgnoreCase(locale.getLanguage());
    } catch (Throwable ignored) {
      return "zh".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }
  }

  private static String describePackage(
      Context context, String packageName, String label, boolean chinese) {
    try {
      PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
      if (chinese) {
        return label
            + " 已安装，版本 "
            + (info.versionName == null ? "?" : info.versionName);
      }
      return label
          + " installed, version "
          + (info.versionName == null ? "?" : info.versionName);
    } catch (Exception ignored) {
      return chinese ? label + " 未安装" : label + " not installed";
    }
  }

  private static boolean hasSuBinary() {
    String[] candidates = {
      "/system/bin/su",
      "/system/xbin/su",
      "/sbin/su",
      "/su/bin/su",
      "/vendor/bin/su",
      "/system/sbin/su"
    };
    for (String path : candidates) {
      if (new File(path).exists()) return true;
    }
    return false;
  }
}
