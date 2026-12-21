package com.hippo.ehviewer.desktop

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO

class ReadPageCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private val png = ByteArrayOutputStream().apply {
        ImageIO.write(BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", this)
    }.toByteArray()

    @Test fun downloadEvictsUndecodablePageWithIntactSignatureAndEndMarker() {
        val file = tmp.newFile("4_normal.img").toPath()
        val damaged = png.clone().apply { fill(0, 16, size - 12) }
        Files.write(file, damaged)
        assertArrayEquals(damaged, ReadPageCache.readValidated(file, forDownload = false))
        assertNull(ReadPageCache.readValidated(file, forDownload = true))
        assertFalse(Files.exists(file))
        assertNull(ReadPageCache.readValidated(file, forDownload = true))
    }

    @Test fun downloadKeepsValidPage() {
        val file = Files.write(tmp.newFile("4_origin.img").toPath(), png)
        assertArrayEquals(png, ReadPageCache.readValidated(file, forDownload = true))
        assertArrayEquals(png, Files.readAllBytes(file))
    }
}
