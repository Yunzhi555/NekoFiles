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

import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;

import android.content.Context;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

public class AppIconModelLoaderFactory implements ModelLoaderFactory<AppIconModel, Drawable> {

  private final Context context;

  public AppIconModelLoaderFactory(Context context) {
    this.context = context.getApplicationContext();
  }

  @NonNull
  @Override
  public ModelLoader<AppIconModel, Drawable> build(@NonNull MultiModelLoaderFactory factory) {
    return new AppIconModelLoader(context);
  }

  @Override
  public void teardown() {}
}
