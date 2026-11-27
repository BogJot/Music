package dev.bogjot.music.video

import androidx.media3.effect.StaticOverlaySettings
import kotlin.math.abs

/**
 * Где слой окажется на кадре — в координатах Media3 (от −1 до 1, ось Y вверх).
 *
 * Media3 ставит слой так, что его точка [overlayX], [overlayY] (−1..1 по самому слою) ложится на
 * точку кадра [frameX], [frameY] (−1..1 по кадру). Обе точки обязаны быть в этих пределах — иначе
 * сборка видео падает. Поэтому слой, середина которого за краем кадра (например, размытая копия
 * текста песни вокруг «карточки в середине»), цепляется не серединой, а ближайшей к краю кадра
 * точкой. [visible] = false — слой целиком за кадром.
 */
internal data class Placement(
    val frameX: Float,
    val frameY: Float,
    val overlayX: Float,
    val overlayY: Float,
    val visible: Boolean,
)

/**
 * Слой размером [layerWidth]×[layerHeight] пикселей кадра (уже с масштабом), середина — в точке
 * ([x], [y]) пикселей кадра [frameWidth]×[frameHeight] (Y вниз, как на картинке).
 */
internal fun placement(
    frameWidth: Int,
    frameHeight: Int,
    layerWidth: Float,
    layerHeight: Float,
    x: Float,
    y: Float,
): Placement {
    val cx = (2f * x / frameWidth - 1f).orZero()
    val cy = (1f - 2f * y / frameHeight).orZero()
    val fx = cx.coerceIn(-1f, 1f)
    val fy = cy.coerceIn(-1f, 1f)
    // Половина слоя в долях кадра.
    val halfWidth = layerWidth / frameWidth
    val halfHeight = layerHeight / frameHeight
    val ox = if (halfWidth > 0f) ((fx - cx) / halfWidth).orZero() else 0f
    val oy = if (halfHeight > 0f) ((fy - cy) / halfHeight).orZero() else 0f
    return Placement(
        frameX = fx,
        frameY = fy,
        overlayX = ox.coerceIn(-1f, 1f),
        overlayY = oy.coerceIn(-1f, 1f),
        visible = abs(ox) <= 1f && abs(oy) <= 1f && halfWidth > 0f && halfHeight > 0f,
    )
}

private fun Float.orZero(): Float = if (isNaN() || isInfinite()) 0f else this

/**
 * Настройки слоя Media3: картинка [bitmapWidth]×[bitmapHeight], увеличенная в [scaleX]×[scaleY],
 * серединой в точку ([x], [y]) кадра. Слой целиком за кадром становится невидимым.
 */
internal fun overlayPlacement(
    frameWidth: Int,
    frameHeight: Int,
    bitmapWidth: Int,
    bitmapHeight: Int,
    x: Float,
    y: Float,
    scaleX: Float,
    scaleY: Float,
): StaticOverlaySettings.Builder {
    val sx = scaleX.orZero()
    val sy = scaleY.orZero()
    val p = placement(frameWidth, frameHeight, bitmapWidth * sx, bitmapHeight * sy, x, y)
    val builder = StaticOverlaySettings.Builder()
        .setBackgroundFrameAnchor(p.frameX, p.frameY)
        .setScale(sx, sy)
    if (p.overlayX != 0f || p.overlayY != 0f) builder.setOverlayFrameAnchor(p.overlayX, p.overlayY)
    if (!p.visible) builder.setAlphaScale(0f)
    return builder
}
