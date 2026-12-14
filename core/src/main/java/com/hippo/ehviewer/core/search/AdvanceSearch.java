package com.hippo.ehviewer.core.search;

/**
 * 高级搜索位（与原 AdvanceSearchTable 常量一致）。
 */
public final class AdvanceSearch {

    public static final int SNAME = 0x1;
    public static final int STAGS = 0x2;
    public static final int SDESC = 0x4;
    public static final int STORR = 0x8;
    public static final int STO = 0x10;
    public static final int SDT1 = 0x20;
    public static final int SDT2 = 0x40;
    public static final int SH = 0x80;
    public static final int SFL = 0x100;
    public static final int SFU = 0x200;
    public static final int SFT = 0x400;

    private AdvanceSearch() {
    }
}
