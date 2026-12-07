package com.sovereign.storyweaver.data

/**
 * WO-003 zero-OOM decode sizing: classic BitmapFactory power-of-two
 * `inSampleSize` computation, kept pure so the comic viewport's sampling
 * math is JVM-testable. Decoded dimensions stay >= target while both axes
 * can be halved again.
 */
object ImageDownsampling {
    fun calculateInSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sampleSize = 1
        var width = srcWidth
        var height = srcHeight
        while (width / 2 >= reqWidth && height / 2 >= reqHeight) {
            width /= 2
            height /= 2
            sampleSize *= 2
        }
        return sampleSize
    }
}
