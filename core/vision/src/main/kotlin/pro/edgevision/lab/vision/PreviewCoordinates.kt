package pro.edgevision.lab.vision

class PreviewCoordinates(
    imageWidth: Int,
    imageHeight: Int,
    private val viewWidth: Float,
    viewHeight: Float,
    private val mirrored: Boolean,
) {
    val scale = maxOf(viewWidth / imageWidth, viewHeight / imageHeight)
    private val offsetX = (viewWidth - imageWidth * scale) / 2
    private val offsetY = (viewHeight - imageHeight * scale) / 2

    fun x(pixel: Float): Float {
        val projected = pixel * scale + offsetX
        return if (mirrored) viewWidth - projected else projected
    }

    fun y(pixel: Float): Float = pixel * scale + offsetY
}
