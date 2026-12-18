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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class LogEntry {
  private static final ThreadLocal<SimpleDateFormat> FORMATTER =
      ThreadLocal.withInitial(
          () -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US));

  private final long id;
  private final long timestamp;
  private final LogLevel level;
  private final String tag;
  private final String message;
  private final String stackTrace;

  public LogEntry(
      long id,
      long timestamp,
      LogLevel level,
      String tag,
      String message,
      String stackTrace) {
    this.id = id;
    this.timestamp = timestamp;
    this.level = level;
    this.tag = tag;
    this.message = message;
    this.stackTrace = stackTrace;
  }

  public long getId() {
    return id;
  }

  public long getTimestamp() {
    return timestamp;
  }

  public LogLevel getLevel() {
    return level;
  }

  public String getTag() {
    return tag;
  }

  public String getMessage() {
    return message;
  }

  public String getStackTrace() {
    return stackTrace;
  }

  public String format(boolean redactPaths) {
    String time = FORMATTER.get().format(new Date(timestamp));
    StringBuilder builder =
        new StringBuilder()
            .append(time)
            .append(" [")
            .append(level.getLabel())
            .append("] [")
            .append(tag)
            .append("] ")
            .append(message == null ? "" : message);
    if (stackTrace != null && !stackTrace.isEmpty()) {
      builder.append('\n').append(stackTrace);
    }
    return LogSanitizer.sanitize(builder.toString(), redactPaths);
  }
}
