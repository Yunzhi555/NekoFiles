/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem.webdav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WebDavConnectionTest {

    @Test
    fun parsesWebDavUriWithCredentialsAndPath() {
        val info = WebDavConnectionInfo.parse("webdav://user:p%40ss@example.com:8080/dav/my%20docs/")
        assertNotNull(info)
        info!!
        assertEquals("webdav", info.scheme)
        assertEquals("example.com", info.host)
        assertEquals(8080, info.port)
        assertEquals("user", info.username)
        assertEquals("p@ss", info.password)
        assertEquals("/dav/my docs/", info.basePath)
        assertEquals("http://example.com:8080", info.httpBase)
        assertEquals(
            "http://example.com:8080/dav/my%20docs/file%20name.txt",
            info.httpUrlForDecodedPath("/dav/my docs/file name.txt"),
        )
    }

    @Test
    fun parsesWebDavsUriWithoutPort() {
        val info = WebDavConnectionInfo.parse("webdavs://alice@dav.example.com/files")
        assertNotNull(info)
        info!!
        assertEquals("webdavs", info.scheme)
        assertEquals(0, info.port)
        assertEquals("alice", info.username)
        assertNull(info.password)
        assertEquals("https://dav.example.com", info.httpBase)
        assertEquals("/files", info.basePath)
    }

    @Test
    fun rejectsNonWebDavUri() {
        assertNull(WebDavConnectionInfo.parse("ftp://host/path"))
        assertNull(WebDavConnectionInfo.parse(null))
        assertNull(WebDavConnectionInfo.parse("webdav://"))
    }

    @Test
    fun buildUriRoundTripsAndEncodesSpecialCharacters() {
        val uri =
            WebDavConnections.buildUri(
                secure = true,
                host = "https://dav.example.com/",
                port = "8443",
                path = "/dav/我的 文件",
                username = "a@b",
                password = "p:w,d&x",
            )
        val info = WebDavConnectionInfo.parse(uri)
        assertNotNull(info)
        info!!
        assertEquals("webdavs", info.scheme)
        assertEquals("dav.example.com", info.host)
        assertEquals(8443, info.port)
        assertEquals("a@b", info.username)
        assertEquals("p:w,d&x", info.password)
        assertEquals("/dav/我的 文件", info.basePath)
    }
}
