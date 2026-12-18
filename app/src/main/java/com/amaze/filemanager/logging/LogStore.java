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

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

/**
 * Single place for NekoFiles runtime logs: memory ring buffer for the UI, rotating file storage
 * (5 MB per file, 2 backups) and export helpers.
 */
public final class LogStore {
  public static final long MAX_FILE_SIZE_BYTES = 5L * 1024L * 1024L;
  public static final int MAX_BACKUP_FILES = 2;
  public static final int MAX_MEMORY_ENTRIES = 3000;

  public interface Listener {
    void onLogAdded(LogEntry entry);

    void onLogCleared();
  }

  private static final LogStore INSTANCE = new LogStore();

  private final ArrayDeque<LogEntry> entries = new ArrayDeque<>();
  private final List<Listener> listeners = new CopyOnWriteArrayList<>();
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final ExecutorService writer =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread thread = new Thread(r, "NekoFiles-LogWriter");
            thread.setDaemon(true);
            return thread;
          });
  private final Object entryLock = new Object();
  private final Object diskLock = new Object();
  private final AtomicLong generation = new AtomicLong(0);
  private final AtomicLong entryId = new AtomicLong(1);

  private Context appContext;
  private File logDir;
  private File logFile;
  private boolean initialized = false;

  private LogStore() {}

  public static LogStore getInstance() {
    return INSTANCE;
  }

  public void init(Context context) {
    if (context == null) return;
    Context app = context.getApplicationContext();
    if (app == null) app = context;
    synchronized (entryLock) {
      if (initialized) return;
      appContext = app;
      logDir = new File(app.getFilesDir(), "logs");
      logFile = new File(logDir, "nekofiles.log");
      //noinspection ResultOfMethodCallIgnored
      logDir.mkdirs();
      List<LogEntry> pending = new ArrayList<>(entries);
      for (LogEntry entry : pending) {
        writeFormatted(entry.format(shouldRedactPaths()));
      }
      initialized = true;
      String session =
          new LogEntry(
                  entryId.getAndIncrement(),
                  System.currentTimeMillis(),
                  LogLevel.INFO,
                  LogTag.LOG,
                  "---- log session started ----",
                  null)
              .format(shouldRedactPaths());
      writeFormatted(session);
    }
  }

  public boolean isInitialized() {
    return initialized;
  }

  public void add(LogLevel level, String tag, String message, Throwable throwable) {
    add(level, tag, message, throwable == null ? null : stackTraceOf(throwable));
  }

  public void add(LogLevel level, String tag, String message, String stackTrace) {
    if (level == null) level = LogLevel.INFO;
    if (tag == null || tag.isEmpty()) tag = LogTag.APP;
    String cleanMessage = LogSanitizer.sanitizeCredentials(message == null ? "" : message);
    String cleanStack = LogSanitizer.sanitizeCredentials(stackTrace);
    LogEntry entry =
        new LogEntry(
            entryId.getAndIncrement(),
            System.currentTimeMillis(),
            level,
            tag,
            cleanMessage,
            cleanStack);

    synchronized (entryLock) {
      entries.addLast(entry);
      while (entries.size() > MAX_MEMORY_ENTRIES) {
        entries.removeFirst();
      }
    }
    notifyAdded(entry);

    final long currentGeneration = generation.get();
    if (initialized) {
      final boolean redact = shouldRedactPaths();
      final String line = entry.format(redact);
      writer.execute(
          () -> {
            if (currentGeneration != generation.get()) return;
            writeFormatted(line);
          });
    }
  }

  public List<LogEntry> snapshot() {
    synchronized (entryLock) {
      return new ArrayList<>(entries);
    }
  }

  public void addListener(Listener listener) {
    if (listener != null && !listeners.contains(listener)) {
      listeners.add(listener);
    }
  }

  public void removeListener(Listener listener) {
    listeners.remove(listener);
  }

  public void clear() {
    generation.incrementAndGet();
    synchronized (entryLock) {
      entries.clear();
    }
    writer.execute(
        () -> {
          synchronized (diskLock) {
            deleteQuietly(logFile);
            for (int i = 1; i <= MAX_BACKUP_FILES; i++) {
              deleteQuietly(backupFile(i));
            }
          }
        });
    mainHandler.post(
        () -> {
          for (Listener listener : listeners) {
            listener.onLogCleared();
          }
        });
  }

  public void flush() {
    try {
      writer.submit(() -> {}).get(1, TimeUnit.SECONDS);
    } catch (Exception ignored) {
      // best effort
    }
  }

  /** Exports all persisted logs (backup + current) with a metadata header into a shareable file. */
  public File export(Context context, boolean redactPaths) throws IOException {
    flush();
    Context ctx = context.getApplicationContext() == null ? context : context.getApplicationContext();
    File exportDir = new File(new File(ctx.getCacheDir(), "logs"), "export");
    //noinspection ResultOfMethodCallIgnored
    exportDir.mkdirs();
    String stamp =
        new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
            .format(new Date());
    File exportFile = new File(exportDir, "NekoFiles-log-" + stamp + ".txt");

    StringBuilder content = new StringBuilder();
    content.append(LogExporter.buildHeader(ctx, redactPaths));

    List<String> lines = readPersistedLogLines();
    if (lines.isEmpty()) {
      List<LogEntry> memory = snapshot();
      for (LogEntry entry : memory) {
        content.append(entry.format(redactPaths)).append('\n');
      }
    } else {
      for (String line : lines) {
        content
            .append(LogSanitizer.sanitize(line, redactPaths))
            .append('\n');
      }
    }

    try (BufferedWriter out =
        new BufferedWriter(
            new OutputStreamWriter(new FileOutputStream(exportFile), StandardCharsets.UTF_8))) {
      out.write(content.toString());
    }
    return exportFile;
  }

  public boolean shouldRedactPaths() {
    if (appContext == null) return true;
    try {
      SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
      return prefs.getBoolean(PreferencesConstants.PREFERENCE_LOG_REDACT_PATHS, true);
    } catch (Throwable ignored) {
      return true;
    }
  }

  public long getTotalLogSizeBytes() {
    long total = 0;
    synchronized (diskLock) {
      if (logFile != null) total += logFile.length();
      for (int i = 1; i <= MAX_BACKUP_FILES; i++) {
        total += backupFile(i).length();
      }
    }
    return total;
  }

  public File getLogFile() {
    return logFile;
  }

  private List<String> readPersistedLogLines() {
    List<String> lines = new ArrayList<>();
    synchronized (diskLock) {
      for (int i = MAX_BACKUP_FILES; i >= 1; i--) {
        readLines(backupFile(i), lines);
      }
      readLines(logFile, lines);
    }
    return lines;
  }

  private void readLines(File file, List<String> target) {
    if (file == null || !file.exists() || file.length() == 0) return;
    try (java.io.BufferedReader reader =
        new java.io.BufferedReader(
            new java.io.InputStreamReader(
                new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        target.add(line);
      }
    } catch (IOException ignored) {
      // ignore unreadable log fragments
    }
  }

  private void writeFormatted(String line) {
    if (line == null) return;
    if (line.length() > 200_000) {
      line = line.substring(0, 200_000) + "...[truncated]";
    }
    byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
    synchronized (diskLock) {
      if (logDir == null || logFile == null) return;
      if (!logDir.exists()) {
        //noinspection ResultOfMethodCallIgnored
        logDir.mkdirs();
      }
      try {
        if (logFile.exists() && logFile.length() + bytes.length > MAX_FILE_SIZE_BYTES) {
          rotateLocked();
        }
        try (FileOutputStream out = new FileOutputStream(logFile, true)) {
          out.write(bytes);
        }
      } catch (IOException ignored) {
        // never let logging break app flows
      }
    }
  }

  private void rotateLocked() {
    File oldest = backupFile(MAX_BACKUP_FILES);
    deleteQuietly(oldest);
    for (int i = MAX_BACKUP_FILES - 1; i >= 1; i--) {
      File from = backupFile(i);
      File to = backupFile(i + 1);
      if (from.exists()) {
        //noinspection ResultOfMethodCallIgnored
        from.renameTo(to);
      }
    }
    if (logFile.exists()) {
      //noinspection ResultOfMethodCallIgnored
      logFile.renameTo(backupFile(1));
    }
  }

  private File backupFile(int index) {
    return new File(logDir, "nekofiles.log." + index);
  }

  private void deleteQuietly(File file) {
    if (file != null && file.exists()) {
      //noinspection ResultOfMethodCallIgnored
      file.delete();
    }
  }

  private void notifyAdded(LogEntry entry) {
    mainHandler.post(
        () -> {
          for (Listener listener : listeners) {
            listener.onLogAdded(entry);
          }
        });
  }

  private static String stackTraceOf(Throwable throwable) {
    StringWriter writer = new StringWriter();
    throwable.printStackTrace(new PrintWriter(writer));
    return writer.toString().trim();
  }

  public String formatEntryForDisplay(LogEntry entry, boolean redactPaths) {
    return entry.format(redactPaths);
  }

  public static String formatSize(long bytes) {
    if (bytes < 1024) return bytes + " B";
    double kb = bytes / 1024.0;
    if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb);
    return String.format(java.util.Locale.US, "%.2f MB", kb / 1024.0);
  }

}
