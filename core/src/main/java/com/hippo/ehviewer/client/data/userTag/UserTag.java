package com.hippo.ehviewer.client.data.userTag;

public class UserTag {

    public String userTagId;
    public String tagName;
    public boolean watched;
    public boolean hidden;
    public String color;
    public int tagWeight;

    public UserTag() {
    }

    public String getName() {
        return tagName;
    }

    public long getId() {
        return Long.parseLong(userTagId.substring(8));
    }

    public String deleteParam() {
        return "usertag_action=mass" +
                "&tagname_new=" +
                "&tagcolor_new=" +
                "&tagweight_new=" + tagWeight
                + "&modify_usertags%5B%5D=" + getId() +
                "&usertag_target=0";
    }
}
