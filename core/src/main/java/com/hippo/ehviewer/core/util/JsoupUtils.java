package com.hippo.ehviewer.core.util;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public final class JsoupUtils {

    private JsoupUtils() {
    }

    public static Element getElementByClass(Document doc, String className) {
        Elements elements = doc.getElementsByClass(className);
        return elements.isEmpty() ? null : elements.get(0);
    }

    public static Element getElementByClass(Element element, String className) {
        Elements elements = element.getElementsByClass(className);
        return elements.isEmpty() ? null : elements.get(0);
    }

    public static Elements getElementsByClass(Element element, String className) {
        Elements elements = element.getElementsByClass(className);
        return elements.isEmpty() ? null : elements;
    }

    public static Element getElementByTag(Element element, String tagName) {
        Elements elements = element.getElementsByTag(tagName);
        return elements.isEmpty() ? null : elements.get(0);
    }
}
