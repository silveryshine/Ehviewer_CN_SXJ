package com.hippo.ehviewer.dao;

public class BlackList {

    public Long id;
    public String badgayname;
    public String reason;
    public String angrywith;
    public String add_time;
    public Integer mode;

    public BlackList() {
    }

    public BlackList(String badgayname) {
        this.badgayname = badgayname;
    }
}
