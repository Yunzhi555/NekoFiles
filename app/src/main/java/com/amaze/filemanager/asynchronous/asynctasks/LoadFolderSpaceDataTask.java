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

package com.amaze.filemanager.asynchronous.asynctasks;

import static com.amaze.filemanager.utils.Utils.getColor;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.afollestad.materialdialogs.Theme;
import com.amaze.filemanager.R;
import com.amaze.filemanager.adapters.data.CompressedObjectParcelable;
import com.amaze.filemanager.filesystem.HybridFileParcelable;
import com.amaze.filemanager.filesystem.compressed.CompressedHelper;
import com.amaze.filemanager.filesystem.compressed.showcontents.Decompressor;
import com.amaze.filemanager.ui.dialogs.GeneralDialogCreation;
import com.amaze.filemanager.ui.theme.AppTheme;
import com.github.mikephil.charting.charts.PieChart;
import com.github.mikephil.charting.data.PieData;
import com.github.mikephil.charting.data.PieDataSet;
import com.github.mikephil.charting.data.PieEntry;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.FileHeader;

import android.content.Context;
import android.graphics.Color;
import android.os.AsyncTask;
import android.text.SpannableString;
import android.text.format.Formatter;
import android.view.View;

import androidx.core.util.Pair;

/**
 * Loads the size breakdown chart for the properties dialog. The chart only describes the selected
 * folder / archive / file itself (never the whole device storage).
 */
public class LoadFolderSpaceDataTask extends AsyncTask<Void, Long, Pair<String, List<PieEntry>>> {

  private static final int MAX_SLICES = 6;

  private static int[] COLORS;

  private final Context context;
  private final AppTheme appTheme;
  private final PieChart chart;
  private final HybridFileParcelable file;

  public LoadFolderSpaceDataTask(
      Context c, AppTheme appTheme, PieChart chart, HybridFileParcelable f) {
    context = c;
    this.appTheme = appTheme;
    this.chart = chart;
    file = f;
    COLORS =
        new int[] {
          getColor(c, R.color.piechart_red),
          getColor(c, R.color.piechart_blue),
          getColor(c, R.color.piechart_green),
          getColor(c, R.color.piechart_yellow),
          getColor(c, R.color.piechart_purple),
          getColor(c, R.color.piechart_teal),
          getColor(c, R.color.piechart_orange)
        };
  }

  @Override
  protected Pair<String, List<PieEntry>> doInBackground(Void... params) {
    Map<String, Long> breakdown = new LinkedHashMap<>();
    long totalSize = 0;
    try {
      String path = file.getPath();
      File localFile = new File(path);

      if (file.isDirectory(context) || (localFile.exists() && localFile.isDirectory())) {
        File[] children = localFile.listFiles();
        if (children != null) {
          for (File child : children) {
            if (isCancelled()) return null;
            long size = computeSize(child);
            if (size > 0) {
              breakdown.merge(child.getName(), size, Long::sum);
              totalSize += size;
              publishProgress(Long.valueOf(totalSize));
            }
          }
        }
      } else if (CompressedHelper.isFileExtractable(path) && localFile.exists()) {
        readArchiveBreakdown(localFile, path, breakdown);
        for (long size : breakdown.values()) totalSize += size;
      } else {
        long length = file.length(context);
        totalSize = length;
        if (length > 0) {
          breakdown.put(file.getName(context), length);
        }
      }
    } catch (Throwable t) {
      // Fall back to the file length only; never crash the properties dialog.
      long length = 0;
      try {
        length = file.length(context);
      } catch (Throwable ignored) {
      }
      if (length > 0 && breakdown.isEmpty()) {
        breakdown.put(file.getName(context), length);
        totalSize = length;
      }
    }

    List<PieEntry> entries = buildEntries(breakdown, totalSize);
    return new Pair<>(Formatter.formatFileSize(context, totalSize), entries);
  }

  private List<PieEntry> buildEntries(Map<String, Long> breakdown, long totalSize) {
    List<PieEntry> entries = new ArrayList<>();
    if (breakdown.isEmpty() || totalSize <= 0) return entries;

    List<Map.Entry<String, Long>> sorted = new ArrayList<>(breakdown.entrySet());
    Collections.sort(sorted, (a, b) -> Long.compare(b.getValue(), a.getValue()));

    long others = 0;
    for (int i = 0; i < sorted.size(); i++) {
      Map.Entry<String, Long> entry = sorted.get(i);
      if (i < MAX_SLICES) {
        entries.add(new PieEntry(entry.getValue(), shorten(entry.getKey())));
      } else {
        others += entry.getValue();
      }
    }
    if (others > 0) {
      entries.add(new PieEntry(others, context.getString(R.string.properties_other_items)));
    }
    return entries;
  }

  private void readArchiveBreakdown(File localFile, String path, Map<String, Long> breakdown)
      throws Exception {
    String lower = path.toLowerCase(Locale.ROOT);
    boolean zipLike =
        lower.endsWith(".zip")
            || lower.endsWith(".jar")
            || lower.endsWith(".apk")
            || lower.endsWith(".apks");
    if (zipLike) {
      ZipFile zipFile = new ZipFile(localFile);
      if (zipFile.isValidZipFile()) {
        List<FileHeader> headers = zipFile.getFileHeaders();
        for (FileHeader header : headers) {
          if (header == null || header.isDirectory()) continue;
          String name = header.getFileName();
          if (name == null) continue;
          name = name.replace('\\', '/');
          if (name.startsWith("/")) name = name.substring(1);
          if (name.isEmpty()) continue;
          int slash = name.indexOf('/');
          String topLevel = slash > 0 ? name.substring(0, slash) : name;
          if (topLevel.isEmpty()) continue;
          long size = Math.max(0, header.getUncompressedSize());
          if (size > 0) breakdown.merge(topLevel, size, Long::sum);
        }
      }
      return;
    }

    // Non-zip archives: use the existing decompressor helpers to list top-level entries.
    Decompressor decompressor = CompressedHelper.getCompressorInstance(context, localFile);
    if (decompressor != null) {
      ArrayList<CompressedObjectParcelable> elements =
          decompressor.changePath("", false).call();
      for (CompressedObjectParcelable element : elements) {
        if (element == null || element.name == null) continue;
        String name = element.name;
        if (name.endsWith("/") && name.length() > 1) {
          name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty() || element.size <= 0) continue;
        breakdown.merge(name, element.size, Long::sum);
      }
    }
  }

  private long computeSize(File file) {
    if (file == null) return 0;
    if (isCancelled()) return 0;
    if (!file.isDirectory()) return Math.max(0, file.length());
    long size = 0;
    File[] children = file.listFiles();
    if (children != null) {
      for (File child : children) {
        if (isCancelled()) return size;
        size += computeSize(child);
      }
    }
    return size;
  }

  private String shorten(String name) {
    if (name == null) return "";
    return name.length() > 18 ? name.substring(0, 16) + "…" : name;
  }

  @Override
  protected void onProgressUpdate(Long[] dataArray) {
    if (dataArray != null && dataArray.length > 0 && dataArray[0] != null) {
      chart.setCenterText(
          new SpannableString(
              context.getString(R.string.total)
                  + "\n"
                  + Formatter.formatFileSize(context, dataArray[0])));
    }
  }

  @Override
  protected void onPostExecute(Pair<String, List<PieEntry>> data) {
    if (data == null || data.second == null || data.second.isEmpty()) {
      chart.setVisibility(View.GONE);
      return;
    }
    updateChart(data.first, data.second);
    chart.notifyDataSetChanged();
    chart.invalidate();
  }

  private void updateChart(String totalSpace, List<PieEntry> entries) {
    boolean isDarkTheme = appTheme.getMaterialDialogTheme() == Theme.DARK;

    PieDataSet set = new PieDataSet(entries, null);
    set.setColors(COLORS);
    set.setXValuePosition(PieDataSet.ValuePosition.OUTSIDE_SLICE);
    set.setYValuePosition(PieDataSet.ValuePosition.OUTSIDE_SLICE);
    set.setSliceSpace(5f);
    set.setAutomaticallyDisableSliceSpacing(true);
    set.setValueLinePart2Length(1.05f);
    set.setSelectionShift(0f);

    PieData pieData = new PieData(set);
    pieData.setValueFormatter(new GeneralDialogCreation.SizeFormatter(context));
    pieData.setValueTextColor(isDarkTheme ? Color.WHITE : Color.BLACK);

    chart.setCenterText(
        new SpannableString(context.getString(R.string.total) + "\n" + totalSpace));
    chart.setData(pieData);
  }
}
