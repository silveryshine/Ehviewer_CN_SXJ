package com.hippo.ehviewer.client;

import com.hippo.ehviewer.client.data.Tag;
import com.hippo.ehviewer.core.codec.Base64;
import com.hippo.ehviewer.core.util.Pair;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 标签翻译库（从 Android app 侧迁移到 core）。
 *
 * 数据格式：4 字节大端正文长度 + 正文；正文每行 `english\rbase64(chinese)`。
 */
public final class EhTagDatabase {

    public static final Map<String, String> NAMESPACE_TO_PREFIX = new HashMap<>();
    public static final Map<String, String> PREFIX_TO_NAMESPACE = new HashMap<>();

    static {
        NAMESPACE_TO_PREFIX.put("rows", "n:");
        NAMESPACE_TO_PREFIX.put("artist", "a:");
        NAMESPACE_TO_PREFIX.put("cosplayer", "cos:");
        NAMESPACE_TO_PREFIX.put("character", "c:");
        NAMESPACE_TO_PREFIX.put("female", "f:");
        NAMESPACE_TO_PREFIX.put("group", "g:");
        NAMESPACE_TO_PREFIX.put("language", "l:");
        NAMESPACE_TO_PREFIX.put("location", "loc:");
        NAMESPACE_TO_PREFIX.put("male", "m:");
        NAMESPACE_TO_PREFIX.put("misc", "");
        NAMESPACE_TO_PREFIX.put("mixed", "x:");
        NAMESPACE_TO_PREFIX.put("other", "o:");
        NAMESPACE_TO_PREFIX.put("parody", "p:");
        NAMESPACE_TO_PREFIX.put("reclass", "r:");
        PREFIX_TO_NAMESPACE.put("n:", "rows");
        PREFIX_TO_NAMESPACE.put("a:", "artist");
        PREFIX_TO_NAMESPACE.put("cos:", "cosplayer");
        PREFIX_TO_NAMESPACE.put("c:", "character");
        PREFIX_TO_NAMESPACE.put("f:", "female");
        PREFIX_TO_NAMESPACE.put("g:", "group");
        PREFIX_TO_NAMESPACE.put("l:", "language");
        PREFIX_TO_NAMESPACE.put("loc:", "location");
        PREFIX_TO_NAMESPACE.put("m:", "male");
        PREFIX_TO_NAMESPACE.put("", "misc");
        PREFIX_TO_NAMESPACE.put("x:", "mixed");
        PREFIX_TO_NAMESPACE.put("o:", "other");
        PREFIX_TO_NAMESPACE.put("p:", "parody");
        PREFIX_TO_NAMESPACE.put("r:", "reclass");
    }

    private final List<Tag> tagList = new ArrayList<>();
    private final Map<String, String> translations = new HashMap<>();

    public EhTagDatabase(byte[] data) {
        if (data == null || data.length < 4) {
            throw new IllegalArgumentException("Invalid tag database");
        }
        int totalBytes = ((data[0] & 0xff) << 24)
                | ((data[1] & 0xff) << 16)
                | ((data[2] & 0xff) << 8)
                | (data[3] & 0xff);
        if (totalBytes < 0 || totalBytes > data.length - 4) {
            throw new IllegalArgumentException("Invalid tag database length: " + totalBytes);
        }
        String source = new String(data, 4, totalBytes, StandardCharsets.UTF_8);
        for (String line : source.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            if (line.contains("\r")) {
                String english = canonicalEnglish(line);
                String chinese = new String(
                        Base64.decode(line.substring(line.indexOf('\r') + 1), Base64.DEFAULT),
                        StandardCharsets.UTF_8);
                Tag tag = new Tag(english, chinese);
                tagList.add(tag);
                translations.put(english, chinese);
            }
        }
    }

    private static String canonicalEnglish(String line) {
        String englishPart = line.substring(0, line.indexOf('\r'));
        String[] parts = englishPart.split(":", -1);
        if (parts.length != 2) {
            return englishPart;
        }
        String key = parts[0] + ":";
        String namespace = PREFIX_TO_NAMESPACE.get(key);
        return (namespace != null ? namespace : parts[0]) + ":" + parts[1];
    }

    /** 返回 (中文, 英文)，最多 40 条。 */
    public List<Pair<String, String>> suggest(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String query = keyword.trim().toLowerCase(Locale.ROOT);
        List<Pair<String, String>> result = new ArrayList<>();
        for (Tag tag : tagList) {
            if (result.size() >= 40) {
                break;
            }
            if (tag.english.toLowerCase(Locale.ROOT).contains(query)
                    || tag.chinese.toLowerCase(Locale.ROOT).contains(query)) {
                result.add(Pair.create(tag.chinese, tag.english));
            }
        }
        return result;
    }

    public String getTranslation(String englishTag) {
        return englishTag == null ? null : translations.get(englishTag);
    }

    public String getTranslation(String namespace, String tag) {
        if (namespace == null || tag == null) {
            return null;
        }
        String prefix = NAMESPACE_TO_PREFIX.get(namespace);
        if (prefix == null) {
            return null;
        }
        String key = "misc".equals(namespace) ? tag : namespace + ":" + tag;
        return translations.get(key);
    }

    public List<Tag> getTagList() {
        return Collections.unmodifiableList(tagList);
    }

    public static String namespaceToPrefix(String namespace) {
        String prefix = NAMESPACE_TO_PREFIX.get(namespace);
        if (prefix != null) {
            return prefix;
        }
        if (PREFIX_TO_NAMESPACE.containsKey(namespace + ":")) {
            return namespace;
        }
        return null;
    }
}
