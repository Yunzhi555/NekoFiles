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

import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoader.LoadData;
import com.bumptech.glide.signature.ObjectKey;

import android.content.Context;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

public class AppIconModelLoader implements ModelLoader<AppIconModel, Drawable> {

  private final Context context;

  public AppIconModelLoader(Context context) {
    this.context = context.getApplicationContext();
  }

  @Override
  public LoadData<Drawable> buildLoadData(
      @NonNull AppIconModel model, int width, int height, @NonNull Options options) {
    return new LoadData<>(
        new ObjectKey("appicon:" + model.packageName),
        new AppIconDataFetcher(context, model.packageName));
  }

  @Override
  public boolean handles(@NonNull AppIconModel model) {
    return true;
  }
}
