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

import java.util.regex.Pattern;

/** Redacts credentials always, and optionally masks sensitive filesystem paths. */
public final class LogSanitizer {
  private static final Pattern CREDENTIALS =
      Pattern.compile(
          "(?i)\\b(password|passwd|pwd|token|secret|api[_-]?key|authorization|cookie|passphrase)"
              + "(\\s*[:=]\\s*)(\"[^\"]*\"|'[^']*'|\\S+)");
  private static final Pattern BEARER =
      Pattern.compile("(?i)\\b(Bearer\\s+)[A-Za-z0-9._\\-~+/=]+");
  private static final Pattern URL_USERINFO =
      Pattern.compile("(?i)([a-z][a-z0-9+.-]*://)([^/@\\s:]+):([^/@\\s]+)@");
  private static final Pattern SENSITIVE_PATH =
      Pattern.compile(
          "(?<![\\w:/])(/(?:storage|sdcard|mnt|data|Android|system)(?:/[^\\s\"'<>|,;\\]\\[(){}]*)?)");

  private LogSanitizer() {}

  public static String sanitize(String text, boolean redactPaths) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String result = sanitizeCredentials(text);
    if (redactPaths) {
      result = SENSITIVE_PATH.matcher(result).replaceAll("<PATH>");
    }
    return result;
  }

  public static String sanitizeCredentials(String text) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String result = URL_USERINFO.matcher(text).replaceAll("$1<REDACTED>@");
    result = BEARER.matcher(result).replaceAll("$1<REDACTED>");
    result = CREDENTIALS.matcher(result).replaceAll("$1$2<REDACTED>");
    return result;
  }
}
