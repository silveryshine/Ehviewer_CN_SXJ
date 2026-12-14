package com.hippo.ehviewer.client.data;

/**
 * 个人中心首页数据（去 Android 资源依赖的 core 版本）。
 */
public class HomeDetail {

    public long used;
    public long total;

    private long resetCost;
    private long fromGalleryVisits;
    private long fromTorrentCompletions;
    private long fromArchiveDownloads;
    private long fromHentaiAtHome;
    private long currentModerationPower;

    public String getResetCost() {
        return resetCost + " Gp";
    }

    public long resetCost() {
        return resetCost;
    }

    public void setResetCost(long resetCost) {
        this.resetCost = resetCost;
    }

    public String getFromGalleryVisits() {
        return fromGalleryVisits + " Gp";
    }

    public void setFromGalleryVisits(long value) {
        this.fromGalleryVisits = value;
    }

    public String getFromTorrentCompletions() {
        return fromTorrentCompletions + " Gp";
    }

    public void setFromTorrentCompletions(long value) {
        this.fromTorrentCompletions = value;
    }

    public String getFromArchiveDownloads() {
        return fromArchiveDownloads + " Gp";
    }

    public void setFromArchiveDownloads(long value) {
        this.fromArchiveDownloads = value;
    }

    public String getFromHentaiAtHome() {
        return fromHentaiAtHome + " Gp";
    }

    public void setFromHentaiAtHome(long value) {
        this.fromHentaiAtHome = value;
    }

    public String getCurrentModerationPower() {
        return Long.toString(currentModerationPower);
    }

    public void setCurrentModerationPower(long value) {
        this.currentModerationPower = value;
    }

    public String getImageLimits() {
        return total == 0 ? "0/0" : used + "/" + total;
    }

    public String getCountGP() {
        long count = fromArchiveDownloads + fromGalleryVisits + fromHentaiAtHome + fromTorrentCompletions;
        return count + " Gp";
    }
}
