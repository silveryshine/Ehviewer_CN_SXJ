package com.hippo.ehviewer.dao;

public class Filter {

    public Long id;
    public int mode;
    public String text;
    public Boolean enable;

    public Filter() {
    }

    public Filter(int mode, String text) {
        this.mode = mode;
        this.text = text;
        this.enable = true;
    }
}
