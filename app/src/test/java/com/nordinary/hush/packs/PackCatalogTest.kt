package com.nordinary.hush.packs

import com.google.gson.Gson
import com.nordinary.hush.net.HttpClient
import com.nordinary.hush.net.OnlineEndpoints
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PackCatalogTest {

  private val server = MockWebServer()
  private lateinit var catalog: PackCatalog

  @Before
  fun setUp() {
    server.start()
    val base = server.url("/").toString().removeSuffix("/")
    catalog = PackCatalog(
      HttpClient("Hush/test", allowLoopbackHttp = true),
      Gson(),
      OnlineEndpoints("$base/index.json", "$base/api", "$base/freesound"),
    )
  }

  @After
  fun tearDown() {
    server.close()
  }

  @Test
  fun index_keepsInstallablePacks() = runTest {
    server.enqueue(
      MockResponse.Builder().body(
        """
        {"format": 1, "packs": [
          {"id": "rain", "version": 2, "name": "Rain", "url": "https://example.com/rain.hushpack",
           "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
           "size": 1000, "sounds": 4, "licenses": ["CC0-1.0"],
           "translations": {"de": {"name": "Regen", "description": "Regen auf Blättern."}}},
          {"id": "rain", "version": 1, "name": "Rain again", "url": "https://example.com/r.hushpack",
           "sha256": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"},
          {"id": "broken", "version": 1, "name": "Broken", "url": "https://example.com/b.hushpack",
           "sha256": "dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd",
           "translations": {"de": {"name": ""}}},
          {"id": "future", "version": 1, "name": "Future", "url": "https://example.com/f.hushpack",
           "sha256": "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc",
           "minFormat": 9},
          {"id": "plain", "version": 1, "name": "Plain", "url": "http://example.com/p.hushpack", "sha256": "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"},
          {"id": "short", "version": 1, "name": "Short", "url": "https://example.com/s.hushpack", "sha256": "ab"}
        ]}
        """,
      ).build(),
    )

    val packs = catalog.index()
    assertEquals(listOf("rain"), packs.map { it.id })
    assertEquals(4, packs.single().sounds)
    assertEquals(mapOf("de" to PackTexts("Regen", "Regen auf Blättern.")), packs.single().translations)
  }

  @Test
  fun latestRelease_findsThePackAsset() = runTest {
    server.enqueue(
      MockResponse.Builder().body(
        """
        {"name": "Forest sounds", "assets": [
          {"id": 1, "name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
          {"id": 7, "name": "forest-3.hushpack", "size": 5000, "digest": "sha256:0a1b",
           "browser_download_url": "https://example.com/forest-3.hushpack"}
        ]}
        """,
      ).build(),
    )

    val pack = catalog.latestRelease("https://github.com/someone/forest.git")
    assertEquals("/api/repos/someone/forest/releases/latest", server.takeRequest().url.encodedPath)
    assertEquals(
      RepoPack(
        "https://github.com/someone/forest",
        "Forest sounds",
        7,
        "https://example.com/forest-3.hushpack",
        5000,
        "0a1b",
      ),
      pack,
    )
  }

  @Test
  fun latestRelease_reportsMissingDigestAndPack() = runTest {
    server.enqueue(
      MockResponse.Builder().body(
        """{"name": "", "assets": [{"id": 2, "name": "a.hushpack", "size": 9, "browser_download_url": "https://e.com/a.hushpack"}]}""",
      ).build(),
    )
    assertNull(catalog.latestRelease("https://github.com/a/b").sha256)

    server.enqueue(MockResponse.Builder().body("""{"assets": []}""").build())
    assertTrue(
      runCatching {
        catalog.latestRelease("https://github.com/a/b")
      }.exceptionOrNull() is NoPackInReleaseException,
    )
    assertTrue(
      runCatching {
        catalog.latestRelease("https://gitlab.com/a/b")
      }.exceptionOrNull() is InvalidRepoUrlException,
    )
  }
}
