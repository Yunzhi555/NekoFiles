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

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;

/** Bridges existing SLF4J logback output into the unified NekoFiles log store. */
public class NekoLogAppender extends AppenderBase<ILoggingEvent> {

  @Override
  protected void append(ILoggingEvent event) {
    if (event == null) return;
    try {
      LogLevel level =
          LogLevel.fromLabel(String.valueOf(event.getLevel()).toUpperCase(java.util.Locale.US));
      String loggerName = event.getLoggerName();
      String tag = mapTag(loggerName);
      String stackTrace =
          event.getThrowableProxy() == null
              ? null
              : ThrowableProxyUtil.asString(event.getThrowableProxy());
      LogStore.getInstance().add(level, tag, event.getFormattedMessage(), stackTrace);
    } catch (Throwable ignored) {
      // Logging must never crash the app.
    }
  }

  private static String mapTag(String loggerName) {
    if (loggerName == null || loggerName.isEmpty()) {
      return LogTag.APP;
    }
    String lower = loggerName.toLowerCase(java.util.Locale.US);
    if (lower.contains("copy")) return LogTag.COPY;
    if (lower.contains("zip")
        || lower.contains("extract")
        || lower.contains("compress")
        || lower.contains("archive")) {
      return LogTag.ARCHIVE;
    }
    if (lower.contains("ftp")) return LogTag.FTP;
    if (lower.contains("ssh")
        || lower.contains("sftp")
        || lower.contains("smb")
        || lower.contains("webdav")
        || lower.contains("network")
        || lower.contains("cloud")) {
      return LogTag.NETWORK;
    }
    if (lower.contains("operation")
        || lower.contains("deletetask")
        || lower.contains("fileutils")
        || lower.contains("hybridfile")
        || lower.contains("root")) {
      return LogTag.FILE_OP;
    }
    if (lower.contains("search")) return LogTag.SEARCH;
    if (lower.contains("log")) return LogTag.LOG;
    if (lower.contains("vault")) return LogTag.VAULT;
    int index = loggerName.lastIndexOf('.');
    String simple = index >= 0 ? loggerName.substring(index + 1) : loggerName;
    return simple.length() > 24 ? simple.substring(0, 24) : simple;
  }
}
