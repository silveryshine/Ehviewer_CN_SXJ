package com.hippo.ehviewer.dao;

public class DownloadLabel {

    public Long id;
    public String label;
    public long time;

    public DownloadLabel() {
    }

    public DownloadLabel(String label, long time) {
        this.label = label;
        this.time = time;
    }
}
