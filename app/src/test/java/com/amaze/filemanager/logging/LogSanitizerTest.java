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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LogSanitizerTest {

  @Test
  public void credentialsAreAlwaysRedacted() {
    String sanitized =
        LogSanitizer.sanitize(
            "connect ftp://user:secret@example.com password=hunter2 token: abc123 Bearer xyz.123",
            false);
    assertFalse(sanitized.contains("secret"));
    assertFalse(sanitized.contains("hunter2"));
    assertFalse(sanitized.contains("abc123"));
    assertFalse(sanitized.contains("xyz.123"));
    assertTrue(sanitized.contains("<REDACTED>"));
  }

  @Test
  public void sensitivePathsRedactedWhenEnabled() {
    String input = "copy /storage/emulated/0/DCIM/cat.jpg to /sdcard/Pictures/cat.jpg";
    String redacted = LogSanitizer.sanitize(input, true);
    assertFalse(redacted.contains("DCIM"));
    assertFalse(redacted.contains("Pictures"));
    assertEquals("copy <PATH> to <PATH>", redacted);
  }

  @Test
  public void pathsKeptWhenDisabled() {
    String input = "copy /storage/emulated/0/DCIM/cat.jpg";
    assertEquals(input, LogSanitizer.sanitize(input, false));
  }

  @Test
  public void urlsAreNotTreatedAsPaths() {
    String input = "GET https://example.com/storage/item.txt";
    assertEquals(input, LogSanitizer.sanitize(input, true));
  }
}
