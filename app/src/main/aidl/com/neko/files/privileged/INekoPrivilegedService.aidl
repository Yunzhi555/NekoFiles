// Copyright (C) 2026 NekoFiles contributors
// Part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
package com.neko.files.privileged;

import android.os.ParcelFileDescriptor;

/**
 * Privileged file operations executed inside the Shizuku/Sui UserService process (shell or root
 * uid). All paths are absolute local filesystem paths.
 */
interface INekoPrivilegedService {
    /** Returns a short identity string such as "uid=2000(shell)" or "uid=0(root)". */
    String getIdentity();

    /**
     * Lists directory entries. Each entry is encoded as a single string with fields separated by
     * the NUL character: name, size, lastModifiedMillis, isDirectory("1"/"0"), permission.
     */
    String[] list(String path);

    /** Returns a single encoded entry (same format as {@link #list}) or null if not present. */
    String[] stat(String path);

    boolean exists(String path);

    boolean isDirectory(String path);

    long length(String path);

    long lastModified(String path);

    boolean mkdirs(String path);

    boolean createFile(String path);

    boolean delete(String path);

    boolean rename(String src, String dst);

    boolean setLastModified(String path, long time);

    ParcelFileDescriptor openRead(String path);

    ParcelFileDescriptor openWrite(String path, boolean append);

    boolean copy(String src, String dst);

    boolean chmod(String path, int mode);
}
