package com.hippo.ehviewer.dao;

import com.hippo.ehviewer.client.data.GalleryTagGroup;

import java.util.ArrayList;
import java.util.List;

public class GalleryTags {

    public long gid;
    public String rows;
    public String artist;
    public String cosplayer;
    public String character;
    public String female;
    public String group;
    public String language;
    public String male;
    public String misc;
    public String mixed;
    public String other;
    public String parody;
    public String reclass;
    public String location;

    public GalleryTags() {
    }

    public static GalleryTags fromGroups(long gid, GalleryTagGroup[] groups) {
        GalleryTags tags = new GalleryTags();
        tags.gid = gid;
        if (groups == null) {
            return tags;
        }
        for (GalleryTagGroup group : groups) {
            if (group == null || group.groupName == null) {
                continue;
            }
            String value = join(group);
            switch (group.groupName) {
                case "rows": tags.rows = value; break;
                case "artist": tags.artist = value; break;
                case "cosplayer": tags.cosplayer = value; break;
                case "character": tags.character = value; break;
                case "female": tags.female = value; break;
                case "group": tags.group = value; break;
                case "language": tags.language = value; break;
                case "male": tags.male = value; break;
                case "misc": tags.misc = value; break;
                case "mixed": tags.mixed = value; break;
                case "other": tags.other = value; break;
                case "parody": tags.parody = value; break;
                case "reclass": tags.reclass = value; break;
                case "location": tags.location = value; break;
                default: break;
            }
        }
        return tags;
    }

    private static String join(GalleryTagGroup group) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < group.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(group.getTagAt(i));
        }
        return builder.toString();
    }

    /** 转为规范标签列表：artist:foo / female:bar；misc 不带命名空间。 */
    public List<String> toTagList() {
        List<String> result = new ArrayList<>();
        addAll(result, "rows", rows);
        addAll(result, "artist", artist);
        addAll(result, "cosplayer", cosplayer);
        addAll(result, "character", character);
        addAll(result, "female", female);
        addAll(result, "group", group);
        addAll(result, "language", language);
        addAll(result, "male", male);
        addAll(result, null, misc);
        addAll(result, "mixed", mixed);
        addAll(result, "other", other);
        addAll(result, "parody", parody);
        addAll(result, "reclass", reclass);
        addAll(result, "location", location);
        return result;
    }

    private static void addAll(List<String> out, String namespace, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        for (String tag : value.split(",")) {
            String clean = tag.trim();
            if (!clean.isEmpty()) {
                out.add(namespace == null ? clean : namespace + ":" + clean);
            }
        }
    }
}
