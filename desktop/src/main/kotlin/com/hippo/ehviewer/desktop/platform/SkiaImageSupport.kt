package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.ImageDecoder
import com.hippo.ehviewer.core.platform.ImageProbe
import org.jetbrains.skia.Image

/**
 * 基于 Skia 的图片探测/解码，支持 JPEG/PNG/WebP/GIF（与 Compose Desktop 共用 skiko）。
 */
class SkiaImageSupport : ImageProbe, ImageDecoder {

    override fun probe(data: ByteArray): ImageProbe.Size? = try {
        val image = Image.makeFromEncoded(data)
        ImageProbe.Size(image.width, image.height)
    } catch (e: Exception) {
        null
    }

    override fun decode(data: ByteArray): Any = Image.makeFromEncoded(data)
}
