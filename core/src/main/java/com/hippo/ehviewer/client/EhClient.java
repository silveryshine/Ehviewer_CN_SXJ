package com.hippo.ehviewer.client;

import com.hippo.ehviewer.client.data.userTag.TagPushParam;
import com.hippo.ehviewer.client.data.userTag.UserTag;
import com.hippo.ehviewer.client.exception.CancelledException;
import com.hippo.ehviewer.core.AppContext;
import com.hippo.ehviewer.core.platform.Platform;
import com.hippo.ehviewer.core.util.ExceptionUtils;

import java.io.File;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.OkHttpClient;

/**
 * core 版客户端：用 AppContext 的 IO 执行器替代 AsyncTask，用平台 HttpEngine 替代 Android 单例。
 */
public class EhClient {

    public static final int METHOD_SIGN_IN = 0;
    public static final int METHOD_GET_GALLERY_LIST = 1;
    public static final int METHOD_GET_GALLERY_DETAIL = 3;
    public static final int METHOD_GET_PREVIEW_SET = 4;
    public static final int METHOD_GET_RATE_GALLERY = 5;
    public static final int METHOD_GET_COMMENT_GALLERY = 6;
    public static final int METHOD_GET_GALLERY_TOKEN = 7;
    public static final int METHOD_GET_FAVORITES = 8;
    public static final int METHOD_ADD_FAVORITES = 9;
    public static final int METHOD_ADD_FAVORITES_RANGE = 10;
    public static final int METHOD_MODIFY_FAVORITES = 11;
    public static final int METHOD_GET_TORRENT_LIST = 12;
    public static final int METHOD_GET_TOP_LIST = 13;
    public static final int METHOD_GET_PROFILE = 14;
    public static final int METHOD_VOTE_COMMENT = 15;
    public static final int METHOD_IMAGE_SEARCH = 16;
    public static final int METHOD_ARCHIVE_LIST = 17;
    public static final int METHOD_ARCHIVER = 27;
    public static final int METHOD_DOWNLOAD_ARCHIVE = 18;
    public static final int METHOD_DOWNLOAD_ARCHIVER = 28;
    public static final int METHOD_ADD_TAG = 20;
    public static final int METHOD_EDIT_WATCHED = 21;
    public static final int METHOD_DELETE_WATCHED = 22;
    public static final int METHOD_GET_WATCHED = 23;
    public static final int METHOD_GET_NEWS = 24;
    public static final int METHOD_GET_HOME = 25;
    public static final int METHOD_RESET_LIMIT = 26;
    public static final int METHOD_GET_EDIT_COMMENT = 29;

    private final Executor mExecutor;
    private final OkHttpClient mOkHttpClient;
    private final OkHttpClient mImageOkHttpClient;

    public EhClient() {
        Platform platform = AppContext.get().platform();
        mExecutor = AppContext.get().io();
        mOkHttpClient = platform.http().client();
        mImageOkHttpClient = platform.http().imageClient();
    }

    public void execute(EhRequest request) {
        if (request.isCancelled()) {
            request.getCallback().onCancel();
            return;
        }
        Task task = new Task(request.getMethod(), request.getArgs(), request.getCallback(), request.getEhConfig());
        request.task = task;
        mExecutor.execute(task);
    }

    public class Task implements Runnable {

        private final int mMethod;
        private final Object[] mArgs;
        private Callback mCallback;
        private final EhConfig mEhConfig;

        private final AtomicReference<Call> mCall = new AtomicReference<>();
        private final AtomicBoolean mStop = new AtomicBoolean();

        public Task(int method, Object[] args, Callback callback, EhConfig ehConfig) {
            mMethod = method;
            mArgs = args;
            mCallback = callback;
            mEhConfig = ehConfig;
        }

        public void setCall(Call call) throws CancelledException {
            if (mStop.get()) {
                throw new CancelledException();
            }
            mCall.lazySet(call);
        }

        public EhConfig getEhConfig() {
            return mEhConfig;
        }

        public void stop() {
            if (!mStop.compareAndSet(false, true)) {
                return;
            }
            Call call = mCall.get();
            if (call != null) {
                call.cancel();
            }
            Callback callback = mCallback;
            mCallback = null;
            if (callback != null) {
                callback.onCancel();
            }
            mCall.lazySet(null);
        }

        @SuppressWarnings("unchecked")
        @Override
        public void run() {
            Object result;
            try {
                result = dispatch();
            } catch (Throwable e) {
                ExceptionUtils.throwIfFatal(e);
                result = e;
            }
            if (mStop.get()) {
                return;
            }
            Callback callback = mCallback;
            mCallback = null;
            if (callback == null) {
                return;
            }
            if (result instanceof Throwable) {
                callback.onFailure((Exception) result);
                AppContext.get().platform().telemetry().recordException((Throwable) result);
            } else {
                callback.onSuccess(result);
            }
            mCall.lazySet(null);
        }

        private Object dispatch() throws Throwable {
            switch (mMethod) {
                case METHOD_SIGN_IN:
                    return EhEngine.signIn(this, mOkHttpClient, (String) mArgs[0], (String) mArgs[1]);
                case METHOD_GET_GALLERY_LIST:
                    return EhEngine.getGalleryList(this, mOkHttpClient, (String) mArgs[0], (int) mArgs[1]);
                case METHOD_GET_GALLERY_DETAIL:
                    return EhEngine.getGalleryDetail(this, mOkHttpClient, (String) mArgs[0]);
                case METHOD_GET_PREVIEW_SET:
                    return EhEngine.getPreviewSet(this, mOkHttpClient, (String) mArgs[0]);
                case METHOD_GET_RATE_GALLERY:
                    return EhEngine.rateGallery(this, mOkHttpClient, (Long) mArgs[0], (String) mArgs[1],
                            (Long) mArgs[2], (String) mArgs[3], (Float) mArgs[4]);
                case METHOD_GET_COMMENT_GALLERY:
                    return EhEngine.commentGallery(this, mOkHttpClient, (String) mArgs[0],
                            (String) mArgs[1], (String) mArgs[2]);
                case METHOD_GET_EDIT_COMMENT:
                    return EhEngine.getEditComment(this, mOkHttpClient, (Long) mArgs[0], (String) mArgs[1],
                            (Long) mArgs[2], (String) mArgs[3], (Long) mArgs[4]);
                case METHOD_GET_GALLERY_TOKEN:
                    return EhEngine.getGalleryToken(this, mOkHttpClient, (Long) mArgs[0], (String) mArgs[1],
                            (Integer) mArgs[2]);
                case METHOD_GET_FAVORITES:
                    return EhEngine.getFavorites(this, mOkHttpClient, (String) mArgs[0], (Boolean) mArgs[1]);
                case METHOD_ADD_FAVORITES:
                    return EhEngine.addFavorites(this, mOkHttpClient, (Long) mArgs[0], (String) mArgs[1],
                            (Integer) mArgs[2], (String) mArgs[3]);
                case METHOD_ADD_FAVORITES_RANGE:
                    return EhEngine.addFavoritesRange(this, mOkHttpClient, (long[]) mArgs[0],
                            (String[]) mArgs[1], (Integer) mArgs[2]);
                case METHOD_MODIFY_FAVORITES:
                    return EhEngine.modifyFavorites(this, mOkHttpClient, (String) mArgs[0],
                            (long[]) mArgs[1], (Integer) mArgs[2], (Boolean) mArgs[3]);
                case METHOD_GET_TORRENT_LIST:
                    return EhEngine.getTorrentList(this, mOkHttpClient, (String) mArgs[0],
                            (Long) mArgs[1], (String) mArgs[2]);
                case METHOD_GET_TOP_LIST:
                    return EhEngine.getTopList(this, mOkHttpClient, (String) mArgs[0]);
                case METHOD_GET_PROFILE:
                    return EhEngine.getProfile(this, mOkHttpClient);
                case METHOD_VOTE_COMMENT:
                    return EhEngine.voteComment(this, mOkHttpClient, (Long) mArgs[0], (String) mArgs[1],
                            (Long) mArgs[2], (String) mArgs[3], (Long) mArgs[4], (Integer) mArgs[5]);
                case METHOD_IMAGE_SEARCH:
                    return EhEngine.imageSearch(this, mImageOkHttpClient, (File) mArgs[0],
                            (Boolean) mArgs[1], (Boolean) mArgs[2], (Boolean) mArgs[3]);
                case METHOD_ARCHIVE_LIST:
                    return EhEngine.getArchiveList(this, mOkHttpClient, (String) mArgs[0],
                            (Long) mArgs[1], (String) mArgs[2]);
                case METHOD_ARCHIVER:
                    return EhEngine.getArchiver(this, mOkHttpClient, (String) mArgs[0],
                            (Long) mArgs[1], (String) mArgs[2]);
                case METHOD_DOWNLOAD_ARCHIVE:
                    return EhEngine.downloadArchive(this, mOkHttpClient, (Long) mArgs[0],
                            (String) mArgs[1], (String) mArgs[2], (String) mArgs[3]);
                case METHOD_DOWNLOAD_ARCHIVER:
                    return EhEngine.downloadArchiver(this, mOkHttpClient, (String) mArgs[0],
                            (String) mArgs[1], (String) mArgs[2], (String) mArgs[3]);
                case METHOD_ADD_TAG:
                    return EhEngine.addTag(this, mOkHttpClient, (String) mArgs[0], (TagPushParam) mArgs[1]);
                case METHOD_EDIT_WATCHED:
                case METHOD_DELETE_WATCHED:
                    return EhEngine.deleteWatchedTag(this, mOkHttpClient, (String) mArgs[0], (UserTag) mArgs[1]);
                case METHOD_GET_WATCHED:
                    return EhEngine.getWatchedList(this, mOkHttpClient, (String) mArgs[0]);
                case METHOD_GET_NEWS:
                    return EhEngine.getEhNews(this, mOkHttpClient);
                case METHOD_GET_HOME:
                    return EhEngine.getHomeDetail(this, mOkHttpClient);
                case METHOD_RESET_LIMIT:
                    return EhEngine.resetLimit(this, mOkHttpClient);
                default:
                    return new IllegalStateException("Can't detect method " + mMethod);
            }
        }
    }

    public interface Callback<E> {
        void onSuccess(E result);

        void onFailure(Exception e);

        void onCancel();
    }
}
