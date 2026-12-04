package tv.nextv.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageCacheSizeTest {

    private val mb = 1024L * 1024

    @Test
    fun theImageCacheTakesAQuarterOfTheFreeSpaceBetween32And256Mb() {
        // Appareil presque plein : peu d'images gardées, la place reste aux mises à jour.
        assertEquals(32 * mb, imageDiskCacheBytes(40 * mb))
        assertEquals(50 * mb, imageDiskCacheBytes(200 * mb))
        // Beaucoup de place : 256 Mo, comme avant.
        assertEquals(256 * mb, imageDiskCacheBytes(4_000 * mb))
        // Place inconnue (lecture impossible) : le minimum.
        assertEquals(32 * mb, imageDiskCacheBytes(0))
    }
}
