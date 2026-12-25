package com.keke.kynex.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class NewsArticlesTest {
    private static final String FEED = """
        <?xml version="1.0" encoding="utf-16"?>
        <rss xmlns:a10="http://www.w3.org/2005/Atom" version="2.0"><channel>
          <item><title>第 %d 期更新</title><description />
          <pubDate>Mon, 21 Dec 2026 17:00:00 Z</pubDate>
          <a10:link href="https://www.minecraft.net/en-us/article/test" /></item>
        </channel></rss>""";

    @Test void replacesLegacyCacheAndHonorsManualRefresh(@TempDir Path root) throws Exception {
        var old = NewsArticles.rss("<item><title>旧闻</title><link>https://www.minecraft.net/article/old</link></item>");
        JsonFiles.write(root.resolve("cache/minecraft-news.json"), old);
        var calls = new AtomicInteger();
        var downloads = new GameDownloads(address -> new ByteArrayInputStream(
            FEED.formatted(calls.incrementAndGet()).getBytes(StandardCharsets.UTF_16LE)));
        var first = NewsArticles.list(root, downloads, false).getAsJsonArray("articles").get(0).getAsJsonObject();
        assertEquals("第 1 期更新", first.get("title").getAsString());
        assertEquals("https://www.minecraft.net/en-us/article/test", first.get("url").getAsString());
        assertTrue(NewsArticles.list(root, downloads, false).get("cached").getAsBoolean());
        var refreshed = NewsArticles.list(root, downloads, true).getAsJsonArray("articles").get(0).getAsJsonObject();
        assertEquals("第 2 期更新", refreshed.get("title").getAsString());
    }

    @Test void usesCurrentBackupAndKeepsNewerCachedNews(@TempDir Path root) throws Exception {
        var backup = new GameDownloads(address -> {
            if (!address.getPath().equals("/v2/news.json")) throw new IOException("offline");
            return new ByteArrayInputStream("""
                {"entries":[{"id":"1","title":"备用新闻","date":"2026-12-17",
                "readMoreLink":"https://www.minecraft.net/article/news"}]}""".getBytes(StandardCharsets.UTF_8));
        });
        assertTrue(NewsArticles.list(root, backup, false).has("warning"));
        var primary = new GameDownloads(address -> new ByteArrayInputStream(
            FEED.formatted(1).getBytes(StandardCharsets.UTF_16)));
        var fresh = NewsArticles.list(root, primary, false);
        assertFalse(fresh.has("warning"));
        var stale = NewsArticles.list(root, backup, true);
        assertTrue(stale.get("stale").getAsBoolean());
        assertEquals(fresh.get("articles"), stale.get("articles"));
        var offline = new GameDownloads(address -> { throw new IOException("offline"); });
        assertTrue(NewsArticles.list(root, offline, true).get("stale").getAsBoolean());
    }
}
