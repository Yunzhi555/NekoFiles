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

/** Canonical module tags used by NekoFiles logging. */
public final class LogTag {
  public static final String APP = "APP";
  public static final String FILE_OP = "FILE_OP";
  public static final String COPY = "COPY";
  public static final String ARCHIVE = "ARCHIVE";
  public static final String NETWORK = "NETWORK";
  public static final String FTP = "FTP";
  public static final String SEARCH = "SEARCH";
  public static final String LOG = "LOG";
  public static final String VAULT = "VAULT";
  public static final String SHARE = "SHARE";
  public static final String APP_INSTALL = "APP_INSTALL";
  public static final String PRIVILEGED = "PRIVILEGED";
  public static final String CRASH = "CRASH";
  public static final String UI = "UI";

  private LogTag() {}
}
