package com.hippo.ehviewer.desktop.cli;

import com.hippo.ehviewer.client.EhClient;
import com.hippo.ehviewer.client.EhEngine;
import com.hippo.ehviewer.client.EhRequest;
import com.hippo.ehviewer.client.EhUrl;
import com.hippo.ehviewer.client.data.ArchiverData;
import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.desktop.TagTranslationStore;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.dao.DownloadInfo;
import com.hippo.ehviewer.spider.SpiderQueen;
import com.hippo.ehviewer.client.parser.GalleryApiParser;
import com.hippo.ehviewer.core.importer.AndroidImportResult;
import com.hippo.ehviewer.core.platform.Platform;
import com.hippo.ehviewer.desktop.DesktopBootstrap;
import com.hippo.ehviewer.desktop.importer.AndroidDbImporter;
import com.hippo.ehviewer.desktop.platform.SqliteRepositories;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Phase 1 CLI：
 * 1) 首页 HTML -> /g/<gid>/<token>；
 * 2) gdata -> GalleryApiParser；
 * 3) 缩略图落盘；
 * 4) Cookie 登录态与 exhentai 检查。
 *
 * Cookie 通过 --cookie 或 EHV_COOKIE 传入后写入本地 SQLite CookieStore；
 * 后续请求由 OkHttp CookieJar 自动携带，不再手工拼 header。
 */
public final class SpikeCli {

    private static final String HOME = "https://e-hentai.org/";
    private static final String API = "https://e-hentai.org/api.php";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Pattern GALLERY_LINK =
            Pattern.compile("^https?://[^/]+/g/(\\d+)/([0-9a-f]+)/?$", Pattern.CASE_INSENSITIVE);

    public static void main(String[] args) throws Exception {
        String cookie = System.getenv("EHV_COOKIE");
        Path outDir = Paths.get("spike-output");
        String token = null;
        long gid = 0L;
        String page = HOME;
        String importDb = null;
        boolean fileWins = false;
        long detailGid = 0L;
        String detailToken = null;
        long detailWaitSeconds = 30L;
        boolean saveCookieOnly = false;
        boolean dumpDownloads = false;
        long downloadGid = 0L;
        String downloadToken = null;
        int downloadIndex = 0;
        long archiveGid = 0L;
        String archiveToken = null;
        boolean dumpLibrary = false;
        boolean tagInfo = false;
        boolean tagUpdate = false;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--gid":
                    gid = Long.parseLong(args[++i]);
                    break;
                case "--token":
                    token = args[++i];
                    break;
                case "--page":
                    page = args[++i];
                    break;
                case "--cookie":
                    cookie = args[++i];
                    break;
                case "--out":
                    outDir = Paths.get(args[++i]);
                    break;
                case "--import-db":
                    importDb = args[++i];
                    break;
                case "--import-policy":
                    fileWins = "file".equalsIgnoreCase(args[++i]);
                    break;
                case "--detail-gid":
                    detailGid = Long.parseLong(args[++i]);
                    break;
                case "--detail-token":
                    detailToken = args[++i];
                    break;
                case "--detail-wait":
                    detailWaitSeconds = Long.parseLong(args[++i]);
                    break;
                case "--save-cookie":
                    saveCookieOnly = true;
                    break;
                case "--dump-downloads":
                    dumpDownloads = true;
                    break;
                case "--download-gid":
                    downloadGid = Long.parseLong(args[++i]);
                    break;
                case "--download-token":
                    downloadToken = args[++i];
                    break;
                case "--download-index":
                    downloadIndex = Integer.parseInt(args[++i]);
                    break;
                case "--archive-gid":
                    archiveGid = Long.parseLong(args[++i]);
                    break;
                case "--archive-token":
                    archiveToken = args[++i];
                    break;
                case "--dump-library":
                    dumpLibrary = true;
                    break;
                case "--tag-info":
                    tagInfo = true;
                    break;
                case "--tag-update":
                    tagUpdate = true;
                    break;
                case "--help":
                    printHelp();
                    return;
                default:
                    throw new IllegalArgumentException("Unknown arg: " + args[i]);
            }
        }

        Platform platform = DesktopBootstrap.init();
        if (dumpDownloads) {
            for (DownloadInfo info : platform.repositories().downloads().getAll()) {
                System.out.println("[downloads] gid=" + info.gid
                        + " token=" + info.token
                        + " state=" + info.state
                        + " progress=" + info.downloaded + "/" + info.total
                        + " thumb=" + info.thumb
                        + " title=" + info.title);
            }
            System.exit(0);
        }
        if (importDb != null) {
            AndroidDbImporter importer = new AndroidDbImporter(
                    (SqliteRepositories) platform.repositories(), Paths.get(importDb));
            AndroidImportResult result = importer.importFromAndroid(fileWins
                    ? AndroidDbImporter.ConflictPolicy.FILE_WINS
                    : AndroidDbImporter.ConflictPolicy.DESKTOP_WINS);
            System.out.println("[import] downloads=" + result.downloads
                    + " labels=" + result.labels
                    + " dirnames=" + result.dirnames
                    + " history=" + result.history
                    + " filters=" + result.filters
                    + " blacklist=" + result.blackList
                    + " favorites=" + result.favorites
                    + " bookmarks=" + result.bookmarks
                    + " tags=" + result.tags
                    + " quickSearch=" + result.quickSearch
                    + " skipped=" + result.skipped
                    + " total=" + result.totalImported());
            System.out.println("[import] backup=" + result.backupPath);
            System.exit(0);
        }

        if (detailGid != 0L && detailToken != null && !detailToken.isEmpty()) {
            System.out.println("[engine] getGalleryDetail " + detailGid + "/" + detailToken);
            runDetail(detailGid, detailToken, detailWaitSeconds);
            System.exit(0);
        }
        if (cookie != null && !cookie.isEmpty()) {
            seedCookies(platform, cookie);
            System.out.println("[0/4] cookies saved to local store");
        } else {
            boolean stored = !platform.cookies().getForDomain("e-hentai.org").isEmpty();
            System.out.println("[0/4] cookies from local store: " + stored);
        }

        if (saveCookieOnly) {
            System.out.println("COOKIE SAVED");
            System.exit(0);
        }

        if (dumpLibrary) {
            for (com.hippo.ehviewer.dao.LibraryItem item
                    : platform.repositories().library().getAll()) {
                System.out.println("[library] gid=" + item.gid
                        + " title=" + item.title
                        + " source=" + item.sourceType
                        + " pages=" + item.pages
                        + " lastPage=" + item.lastPage
                        + " mode=" + item.imageMode
                        + " path=" + item.sourcePath);
            }
            System.exit(0);
        }

        if (tagInfo || tagUpdate) {
            try {
                com.hippo.ehviewer.client.EhTagDatabase db = tagUpdate
                        ? TagTranslationStore.INSTANCE.loadOrUpdate(true, platform.http().client())
                        : TagTranslationStore.INSTANCE.loadCached();
                if (db == null) {
                    System.out.println("[tags] no cached database");
                } else {
                    System.out.println("[tags] entries=" + db.getTagList().size());
                    System.out.println("[tags] suggest(female)=" + db.suggest("female").size());
                }
            } catch (Throwable e) {
                System.out.println("[tags] failed: " + e);
            }
            System.exit(0);
        }

        if (downloadGid != 0L && downloadToken != null && !downloadToken.isEmpty()) {
            runDownload(platform, downloadGid, downloadToken, downloadIndex);
            System.exit(0);
        }

        if (archiveGid != 0L && archiveToken != null && !archiveToken.isEmpty()) {
            runArchiveInfo(platform, archiveGid, archiveToken);
            System.exit(0);
        }

        OkHttpClient client = platform.http().client();

        if (token == null || gid == 0L) {
            System.out.println("[1/4] HTML: " + page);
            String[] found = findGalleryFromHtml(client, page);
            gid = Long.parseLong(found[0]);
            token = found[1];
            System.out.println("      found gid=" + gid + " token=" + token);
        } else {
            System.out.println("[1/4] use provided gid=" + gid + " token=" + token);
        }

        System.out.println("[2/4] gdata");
        String gdata = requestGdata(client, gid, token);
        List<GalleryInfo> list = new ArrayList<>();
        GalleryInfo seed = new GalleryInfo();
        seed.gid = gid;
        seed.token = token;
        list.add(seed);
        GalleryApiParser.parse(gdata, list);
        GalleryInfo info = list.get(0);
        if (info.title == null) {
            throw new IllegalStateException("gdata did not fill title: " + gdata);
        }
        System.out.println("      title=" + info.title);
        System.out.println("      category=" + info.category + " pages=" + info.pages);
        System.out.println("      uploader=" + info.uploader + " rating=" + info.rating);
        if (info.thumb == null || info.thumb.isEmpty()) {
            throw new IllegalStateException("No thumbnail url parsed");
        }

        System.out.println("[3/4] thumbnail: " + info.thumb);
        Files.createDirectories(outDir);
        Path thumb = outDir.resolve(gid + ".jpg");
        byte[] bytes = download(client, info.thumb);
        Files.write(thumb, bytes);
        System.out.println("      saved " + thumb.toAbsolutePath() + " (" + bytes.length + " bytes)");

        System.out.println("[4/4] login check");
        boolean stored = !platform.cookies().getForDomain("e-hentai.org").isEmpty();
        if (!stored) {
            System.out.println("      skipped (no cookies; pass --cookie or EHV_COOKIE)");
        } else {
            System.out.println("      " + checkLogin(client));
            System.out.println("      " + checkEx(client));
        }

        System.out.println("SPIKE OK");
        // OkHttp / Skiko 可能留下非守护线程，显式退出避免 Gradle JavaExec 挂住。
        System.exit(0);
    }

    private static void seedCookies(Platform platform, String raw) {
        for (String part : raw.split(";")) {
            int index = part.indexOf('=');
            if (index <= 0) {
                continue;
            }
            String name = part.substring(0, index).trim();
            String value = part.substring(index + 1).trim();
            for (String host : new String[]{"e-hentai.org", "exhentai.org", "forums.e-hentai.org"}) {
                platform.cookies().put(host, name, value);
            }
        }
    }

    private static String[] findGalleryFromHtml(OkHttpClient client, String page) throws IOException {
        Request request = new Request.Builder().url(page).build();
        String html;
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + page);
            }
            html = response.body().string();
        }
        Document doc = Jsoup.parse(html, page);
        for (org.jsoup.nodes.Element a : doc.select("a[href]")) {
            Matcher m = GALLERY_LINK.matcher(a.attr("href"));
            if (m.matches()) {
                return new String[]{m.group(1), m.group(2)};
            }
        }
        throw new IllegalStateException("No gallery link found in " + page
                + " (title=" + doc.title() + ", length=" + html.length() + ")");
    }

    private static String requestGdata(OkHttpClient client, long gid, String token) throws IOException {
        JSONObject json = new JSONObject();
        json.put("method", "gdata");
        JSONArray gidlist = new JSONArray();
        gidlist.put(new JSONArray().put(gid).put(token));
        json.put("gidlist", gidlist);
        json.put("namespace", 1);
        return post(client, API, json.toString());
    }

    private static String post(OkHttpClient client, String url, String json) throws IOException {
        Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(JSON, json))
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            return response.body().string();
        }
    }

    private static byte[] download(OkHttpClient client, String url) throws IOException {
        Request request = new Request.Builder().url(url).build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            return response.body().bytes();
        }
    }

    private static String checkLogin(OkHttpClient client) throws IOException {
        Request request = new Request.Builder()
                .url("https://e-hentai.org/favorites.php")
                .header("Referer", "https://e-hentai.org/")
                .build();
        try (Response response = client.newCall(request).execute()) {
            String body = response.body().string();
            String finalUrl = response.request().url().toString();
            boolean loggedIn = finalUrl.contains("favorites.php")
                    && body.contains("favcat")
                    && !body.contains("bounce_login");
            return "e-hentai favorites: HTTP " + response.code()
                    + ", loggedIn=" + loggedIn
                    + ", len=" + body.length()
                    + (loggedIn ? "" : ", final=" + finalUrl);
        }
    }

    private static String checkEx(OkHttpClient client) throws IOException {
        Request request = new Request.Builder()
                .url("https://exhentai.org/")
                .header("Referer", "https://e-hentai.org/")
                .build();
        try (Response response = client.newCall(request).execute()) {
            String body = response.body().string();
            boolean ok = response.code() == 200 && body.length() > 1000 && !body.contains("sadpanda");
            return "exhentai home: HTTP " + response.code()
                    + ", accessible=" + ok
                    + ", len=" + body.length();
        }
    }

    private static void runArchiveInfo(Platform platform, long gid, String token) {
        try {
            OkHttpClient client = platform.http().client();
            GalleryDetail detail = EhEngine.getGalleryDetail(
                    null, client, EhUrl.getGalleryDetailUrl(gid, token));
            System.out.println("[archive] detail.archiveUrl=" + detail.archiveUrl);
            if (detail.archiveUrl == null || detail.archiveUrl.isEmpty()) {
                System.out.println("[archive] no archive URL for this gallery");
                return;
            }
            ArchiverData data = EhEngine.getArchiver(
                    null, client, detail.archiveUrl, gid, token);
            System.out.println("[archive] name=" + data.galleryName);
            System.out.println("[archive] funds=" + data.funds);
            System.out.println("[archive] original=" + data.originalCost + " / "
                    + data.originalSize + " url=" + (data.originalUrl != null));
            System.out.println("[archive] resample=" + data.resampleCost + " / "
                    + data.resampleSize + " url=" + (data.resampleUrl != null));
        } catch (Throwable e) {
            System.out.println("[archive] failed: " + e);
            e.printStackTrace();
        }
    }

    private static void runDownload(Platform platform, long gid, String token, int index) {
        try {
            OkHttpClient client = platform.http().client();
            String detailUrl = EhUrl.getGalleryDetailUrl(gid, token);
            GalleryDetail detail = EhEngine.getGalleryDetail(null, client, detailUrl);
            GalleryInfo info = new GalleryInfo();
            info.gid = gid;
            info.token = token;
            info.title = detail.title;
            info.pages = detail.pages;
            SpiderQueen queen = new SpiderQueen(platform.storage(), info, client);
            queen.setDetail(detail);
            StorageRef file = queen.downloadPage(index);
            System.out.println("[download] page=" + index
                    + " file=" + file.name()
                    + " size=" + file.size()
                    + " pages=" + detail.pages);
        } catch (Throwable e) {
            System.out.println("[download] failed: " + e);
            e.printStackTrace();
        }
    }

    private static void runDetail(long gid, String token, long waitSeconds) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        EhClient client = new EhClient();
        EhRequest request = new EhRequest()
                .setMethod(EhClient.METHOD_GET_GALLERY_DETAIL)
                .setArgs("https://e-hentai.org/g/" + gid + "/" + token + "/")
                .setCallback(new EhClient.Callback<GalleryDetail>() {
                    @Override
                    public void onSuccess(GalleryDetail result) {
                        System.out.println("[engine] title=" + result.title);
                        System.out.println("[engine] pages=" + result.pages
                                + " uploader=" + result.uploader
                                + " rating=" + result.rating
                                + " tags=" + (result.tags == null ? 0 : result.tags.length));
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        System.out.println("[engine] failure: " + e);
                        latch.countDown();
                    }

                    @Override
                    public void onCancel() {
                        System.out.println("[engine] cancelled");
                        latch.countDown();
                    }
                });
        client.execute(request);
        if (!latch.await(waitSeconds, TimeUnit.SECONDS)) {
            System.out.println("[engine] timeout after " + waitSeconds + "s");
        }
    }

    private static void printHelp() {
        System.out.println("Usage: spikeCli [--gid N --token HEX] [--page URL] [--cookie \"k=v; ...\"] [--out DIR]");
        System.out.println("       spikeCli --import-db <eh.export.db> [--import-policy desktop|file]");
        System.out.println("       spikeCli --detail-gid N --detail-token HEX [--detail-wait SECONDS]");
        System.out.println("       spikeCli --save-cookie --cookie \"k=v; ...\"   (只写 Cookie，不发请求)");
        System.out.println("       spikeCli --download-gid N --download-token HEX [--download-index 0]");
        System.out.println("       spikeCli --dump-downloads");
    }
}
