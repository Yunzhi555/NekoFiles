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
package com.amaze.filemanager.adapters.glide.appicon;

/** Glide model representing an installed application's icon, resolved by package name. */
public class AppIconModel {

  public final String packageName;

  public AppIconModel(String packageName) {
    this.packageName = packageName;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof AppIconModel)) return false;
    AppIconModel other = (AppIconModel) o;
    return packageName == null ? other.packageName == null : packageName.equals(other.packageName);
  }

  @Override
  public int hashCode() {
    return packageName == null ? 0 : packageName.hashCode();
  }

  @Override
  public String toString() {
    return "AppIconModel{" + packageName + "}";
  }
}
