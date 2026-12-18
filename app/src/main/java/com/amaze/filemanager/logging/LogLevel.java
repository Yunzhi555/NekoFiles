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

public enum LogLevel {
  DEBUG(0, "DEBUG"),
  INFO(1, "INFO"),
  WARN(2, "WARN"),
  ERROR(3, "ERROR");

  private final int priority;
  private final String label;

  LogLevel(int priority, String label) {
    this.priority = priority;
    this.label = label;
  }

  public int getPriority() {
    return priority;
  }

  public String getLabel() {
    return label;
  }

  public static LogLevel fromLabel(String label) {
    if (label != null) {
      for (LogLevel level : values()) {
        if (level.label.equalsIgnoreCase(label)) {
          return level;
        }
      }
    }
    return INFO;
  }
}
