package com.hippo.ehviewer.core.repo;

public interface Repositories {

    DownloadRepository downloads();

    HistoryRepository history();

    BlackListRepository blackList();

    FavoriteRepository localFavorites();

    FilterRepository filters();

    QuickSearchRepository quickSearch();

    BookmarkRepository bookmarks();

    TagCacheRepository tagCache();

    LibraryRepository library();
}
