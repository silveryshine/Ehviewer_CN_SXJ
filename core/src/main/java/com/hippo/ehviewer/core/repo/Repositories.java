package com.hippo.ehviewer.core.repo;

public interface Repositories {

    DownloadRepository downloads();

    HistoryRepository history();

    BlackListRepository blackList();

    FavoriteRepository localFavorites();

    FilterRepository filters();

    BookmarkRepository bookmarks();

    TagCacheRepository tagCache();
}
