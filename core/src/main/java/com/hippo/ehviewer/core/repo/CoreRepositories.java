package com.hippo.ehviewer.core.repo;

/**
 * 供 core 内部（parser、后续 DownloadEngine）使用的静态仓储入口。
 * 未初始化时返回安全默认值，保证单元测试与 CLI 可用。
 */
public final class CoreRepositories {

    private static volatile Repositories repositories;

    private CoreRepositories() {
    }

    public static void init(Repositories value) {
        repositories = value;
    }

    public static Repositories get() {
        return repositories;
    }

    public static boolean isBlacklisted(String uploader) {
        Repositories repos = repositories;
        return repos != null && uploader != null && repos.blackList().contains(uploader);
    }

    public static boolean isLocalFavorite(long gid) {
        Repositories repos = repositories;
        return repos != null && repos.localFavorites().contains(gid);
    }

    public static LibraryRepository library() {
        Repositories repos = repositories;
        return repos == null ? null : repos.library();
    }
}
