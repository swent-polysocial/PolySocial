// Contributors: Claude (Opus 5.5, Anthropic) (the photo sizing, written test-first, #424, from
// #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The JPEG qualities a full photo is tried at, best first, until it fits [FULL_PHOTO_MAX_BYTES].
 */
val FULL_PHOTO_QUALITIES = listOf(80, 70, 60, 50, 40)

/** The JPEG qualities a thumbnail is tried at, best first, until it fits [THUMBNAIL_MAX_BYTES]. */
val THUMBNAIL_QUALITIES = listOf(75, 60, 45, 30)

/** An image's size in pixels. */
data class PixelSize(val width: Int, val height: Int)

/**
 * The size of a [width] × [height] image scaled so its longest side is at most [maxSide], keeping
 * its shape; the short side is rounded and at least 1 pixel. An image that already fits is never
 * enlarged. Null for an image without pixels.
 */
fun scaledSize(width: Int, height: Int, maxSide: Int): PixelSize? {
  if (width <= 0 || height <= 0) return null
  val longest = max(width, height)
  if (longest <= maxSide) return PixelSize(width, height)
  fun scale(side: Int) = max(1, (side.toDouble() * maxSide / longest).roundToInt())
  return PixelSize(scale(width), scale(height))
}

/**
 * The first of [qualities] whose [compress]ed bytes are at most [limit] long, trying them in order,
 * or null when none fits.
 */
fun compressWithin(limit: Int, qualities: List<Int>, compress: (quality: Int) -> ByteArray) =
    qualities.asSequence().map(compress).firstOrNull { it.size <= limit }
