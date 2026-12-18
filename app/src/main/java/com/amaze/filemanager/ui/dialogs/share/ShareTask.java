/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.ui.dialogs.share;

import java.util.ArrayList;

import com.amaze.filemanager.R;
import com.amaze.filemanager.logging.LogTag;
import com.amaze.filemanager.logging.NekoLog;
import com.amaze.filemanager.ui.dialogs.chooser.NekoChooserSheet;
import com.amaze.filemanager.ui.theme.AppTheme;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.AsyncTask;
import android.widget.Toast;

import androidx.fragment.app.FragmentActivity;

/**
 * Launches the NekoFiles share sheet (searchable grid, system-recommended apps + all apps). Falls
 * back to the platform chooser if no fragment host is available.
 */
public class ShareTask extends AsyncTask<String, String, Void> {
  private final Activity contextc;
  private final ArrayList<Uri> sharingUris;
  private String mime = "*/*";

  public ShareTask(Activity context, ArrayList<Uri> sharingUris, AppTheme appTheme, int fab_skin) {
    this.contextc = context;
    this.sharingUris = sharingUris;
  }

  @Override
  protected Void doInBackground(String... strings) {
    if (strings != null && strings.length > 0 && strings[0] != null) {
      mime = strings[0];
    }
    return null;
  }

  private Intent buildShareIntent() {
    Intent shareIntent =
        new Intent(sharingUris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
    shareIntent.setType(mime);
    shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    if (sharingUris.size() == 1) {
      shareIntent.putExtra(Intent.EXTRA_STREAM, sharingUris.get(0));
    } else {
      shareIntent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, sharingUris);
    }
    return shareIntent;
  }

  @Override
  public void onPostExecute(Void v) {
    if (sharingUris == null || sharingUris.isEmpty()) {
      Toast.makeText(contextc, R.string.no_app_found, Toast.LENGTH_SHORT).show();
      return;
    }
    FragmentActivity activity = contextc instanceof FragmentActivity ? (FragmentActivity) contextc : null;
    if (NekoChooserSheet.INSTANCE.showShare(activity, sharingUris, mime)) {
      return;
    }
    try {
      NekoLog.i(LogTag.SHARE, "opening platform chooser as fallback");
      contextc.startActivity(Intent.createChooser(buildShareIntent(), contextc.getString(R.string.share)));
    } catch (Exception e) {
      NekoLog.w(LogTag.SHARE, "failed to open share chooser", e);
      Toast.makeText(contextc, R.string.no_app_found, Toast.LENGTH_SHORT).show();
    }
  }
}
