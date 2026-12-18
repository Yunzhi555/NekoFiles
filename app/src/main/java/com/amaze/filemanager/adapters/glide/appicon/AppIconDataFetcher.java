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

import com.amaze.filemanager.R;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

/** Loads the launcher icon of an installed application on a Glide background thread. */
public class AppIconDataFetcher implements DataFetcher<Drawable> {

  private final Context context;
  private final String packageName;

  public AppIconDataFetcher(Context context, String packageName) {
    this.context = context.getApplicationContext();
    this.packageName = packageName;
  }

  @Override
  public void loadData(Priority priority, DataCallback<? super Drawable> callback) {
    Drawable icon = null;
    try {
      PackageManager pm = context.getPackageManager();
      icon = pm.getApplicationIcon(packageName);
    } catch (Throwable ignored) {
      icon = null;
    }
    if (icon == null) {
      icon = ContextCompat.getDrawable(context, R.drawable.ic_grid_folder_new);
    }
    callback.onDataReady(icon);
  }

  @Override
  public void cleanup() {}

  @Override
  public void cancel() {}

  @NonNull
  @Override
  public Class<Drawable> getDataClass() {
    return Drawable.class;
  }

  @NonNull
  @Override
  public DataSource getDataSource() {
    return DataSource.LOCAL;
  }
}
