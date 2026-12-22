package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.EhEngine;
import com.hippo.ehviewer.client.EhRequestBuilder;
import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.exception.Image509Exception;
import com.hippo.ehviewer.client.parser.GalleryMultiPageViewerParser;
import com.hippo.ehviewer.client.parser.GalleryPageApiParser;
import com.hippo.ehviewer.client.parser.GalleryPageParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class OkHttpPageFetcher implements PageFetcher {

    private static final String[] URL_509_SUFFIX_ARRAY = {"/509.gif", "/509s.gif"};

    private final OkHttpClient mClient;

    public OkHttpPageFetcher(OkHttpClient client) {
        mClient = client;
    }

    ScopedHttpCalls newCallScope() {
        return new ScopedHttpCalls(mClient);
    }

    @Override
    public GalleryPageParser.Result fetchPage(String pageUrl, long gid, String galleryToken) throws Throwable {
        return EhEngine.getGalleryPage(null, mClient, pageUrl, gid, galleryToken);
    }

    @Override
    public GalleryDetail fetchDetail(String detailUrl) throws Throwable {
        return EhEngine.getGalleryDetail(null, mClient, detailUrl);
    }

    @Override
    public GalleryPageApiParser.Result fetchPageApi(long gid, int index, String pToken,
                                                    String showKey, String previousPToken) throws Throwable {
        return EhEngine.getGalleryPageApi(null, mClient, gid, index, pToken, showKey, previousPToken);
    }

    @Override
    public byte[] fetchImage(String imageUrl, String referer) throws Throwable {
        Request request = new EhRequestBuilder(imageUrl, referer).build();
        try (Response response = mClient.newCall(request).execute()) {
            if (response.code() == 509) {
                throw new Image509Exception();
            }
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " for " + imageUrl);
            }
            try (InputStream input = response.body().byteStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16 * 1024];
                while (true) {
                    int read = input.read(buffer);
                    if (read < 0) {
                        break;
                    }
                    DownloadRateLimiter.acquire(read);
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        }
    }

    @Override
    public List<String> fetchPTokens(String url, String referer) throws Throwable {
        Request request = new EhRequestBuilder(url, referer).build();
        try (Response response = mClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code() + " for " + url);
            }
            String body = response.body().string();
            if (is509(body)) {
                throw new Image509Exception();
            }
            return GalleryMultiPageViewerParser.parsePToken(body);
        }
    }

    private static boolean is509(String body) {
        for (String suffix : URL_509_SUFFIX_ARRAY) {
            if (body.contains(suffix)) {
                return true;
            }
        }
        return false;
    }
}
