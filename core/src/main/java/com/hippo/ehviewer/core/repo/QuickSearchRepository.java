package com.hippo.ehviewer.core.repo;

import com.hippo.ehviewer.dao.QuickSearch;

import java.util.List;

public interface QuickSearchRepository {

    List<QuickSearch> getAll();

    void upsert(QuickSearch quickSearch);

    void delete(long id);
}
