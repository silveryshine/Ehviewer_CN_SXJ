package com.hippo.ehviewer.desktop.cli;

import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.parser.GalleryApiParser;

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
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Phase 0 spike CLI：
 * 1) 抓首页 HTML，提取 /g/&lt;gid&gt;/&lt;token&gt; 链接（真实 HTML 链路）；
 * 2) 用真实 GalleryApiParser 走 gdata；
 * 3) 下载缩略图验证图片链路；
 * 4) 可选：带 Cookie 访问收藏页，验证登录态。
 *
 * 用法：
 *   gradle :desktop:spikeCli --args=""
 *   gradle :desktop:spikeCli --args="--gid 123 --token abcdef1234"
 *   gradle :desktop:spikeCli --args="--cookie \"ipb_member_id=...; ipb_pass_hash=...; igneous=...\""
 */
public final class SpikeCli {

    private static final String HOME = "https://e-hentai.org/";
    private static final String API = "https://e-hentai.org/api.php";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Pattern GALLERY_LINK =
            Pattern.compile("^https?://[^/]+/g/(\\d+)/([0-9a-f]+)/?$", Pattern.CASE_INSENSITIVE);
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36";

    public static void main(String[] args) throws Exception {
        String cookie = System.getenv("EHV_COOKIE");
        Path outDir = Paths.get("spike-output");
        String token = null;
        long gid = 0L;
        String page = HOME;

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
                case "--help":
                    printHelp();
                    return;
                default:
                    throw new IllegalArgumentException("Unknown arg: " + args[i]);
            }
        }

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();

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
        byte[] bytes = download(client, info.thumb, cookie);
        Files.write(thumb, bytes);
        System.out.println("      saved " + thumb.toAbsolutePath() + " (" + bytes.length + " bytes)");

        System.out.println("[4/4] login check");
        if (cookie == null || cookie.isEmpty()) {
            System.out.println("      skipped (set EHV_COOKIE or --cookie)");
        } else {
            System.out.println("      " + checkLogin(client, cookie));
            System.out.println("      " + checkEx(client, cookie));
        }

        System.out.println("SPIKE OK");
        // OkHttp / Skiko 可能留下非守护线程，显式退出避免 Gradle JavaExec 挂住。
        System.exit(0);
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

    private static byte[] download(OkHttpClient client, String url, String cookie) throws IOException {
        Request.Builder builder = new Request.Builder().url(url);
        if (cookie != null && !cookie.isEmpty()) {
            builder.header("Cookie", cookie);
        }
        try (Response response = client.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            return response.body().bytes();
        }
    }

    private static String checkLogin(OkHttpClient client, String cookie) throws IOException {
        Request request = new Request.Builder()
                .url("https://e-hentai.org/favorites.php")
                .header("User-Agent", UA)
                .header("Referer", "https://e-hentai.org/")
                .header("Cookie", cookie)
                .build();
        try (Response response = client.newCall(request).execute()) {
            String body = response.body().string();
            String finalUrl = response.request().url().toString();
            // 登录成功：停留在 favorites.php，页面含收藏分类 favcat，且未跳到 bounce_login。
            boolean loggedIn = finalUrl.contains("favorites.php")
                    && body.contains("favcat")
                    && !body.contains("bounce_login");
            return "e-hentai favorites: HTTP " + response.code()
                    + ", loggedIn=" + loggedIn
                    + ", len=" + body.length()
                    + (loggedIn ? "" : ", final=" + finalUrl);
        }
    }

    private static String checkEx(OkHttpClient client, String cookie) throws IOException {
        Request request = new Request.Builder()
                .url("https://exhentai.org/")
                .header("User-Agent", UA)
                .header("Referer", "https://e-hentai.org/")
                .header("Cookie", cookie)
                .build();
        try (Response response = client.newCall(request).execute()) {
            String body = response.body().string();
            boolean ok = response.code() == 200 && body.length() > 1000 && !body.contains("sadpanda");
            return "exhentai home: HTTP " + response.code()
                    + ", accessible=" + ok
                    + ", len=" + body.length();
        }
    }

    private static void printHelp() {
        System.out.println("Usage: spikeCli [--gid N --token HEX] [--page URL] [--cookie \"k=v; ...\"] [--out DIR]");
    }
}
