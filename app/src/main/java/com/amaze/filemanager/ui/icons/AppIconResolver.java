/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.ui.icons;

import android.content.Context;
import android.content.pm.PackageManager;

import androidx.annotation.Nullable;

/**
 * Resolves the application package name for folders under {@code .../Android/data/<pkg>} and
 * {@code .../Android/obb/<pkg>}, so the file list can display the owning app's launcher icon.
 */
public final class AppIconResolver {

  private AppIconResolver() {}

  @Nullable
  public static String packageNameForAppFolder(@Nullable String path) {
    if (path == null) return null;
    String p = path;
    while (p.length() > 1 && p.endsWith("/")) {
      p = p.substring(0, p.length() - 1);
    }
    int slash = p.lastIndexOf('/');
    if (slash <= 0) return null;
    String parent = p.substring(0, slash);
    String name = p.substring(slash + 1);
    if (!(parent.endsWith("/Android/data") || parent.endsWith("/Android/obb"))) return null;
    if (!looksLikePackageName(name)) return null;
    return name;
  }

  public static boolean looksLikePackageName(@Nullable String name) {
    if (name == null || name.isEmpty() || name.length() > 127) return false;
    // Package name: dot separated segments, each starting with a letter, then letters/digits/_.
    int segStart = 0;
    int segments = 0;
    for (int i = 0; i <= name.length(); i++) {
      char c = i < name.length() ? name.charAt(i) : '.';
      if (c == '.') {
        int len = i - segStart;
        if (len <= 0) return false;
        char first = name.charAt(segStart);
        if (!((first >= 'a' && first <= 'z') || (first >= 'A' && first <= 'Z'))) return false;
        segments++;
        segStart = i + 1;
      } else {
        boolean ok =
            (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || c == '_';
        if (!ok) return false;
      }
    }
    return segments >= 2;
  }

  /** True if a launcher icon for {@code packageName} can be resolved on this device. */
  public static boolean isInstalled(@Nullable Context context, @Nullable String packageName) {
    if (context == null || packageName == null) return false;
    try {
      context.getPackageManager().getApplicationIcon(packageName);
      return true;
    } catch (PackageManager.NameNotFoundException e) {
      return false;
    } catch (Throwable t) {
      return false;
    }
  }
}
