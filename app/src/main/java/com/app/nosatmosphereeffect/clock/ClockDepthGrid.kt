package com.app.nosatmosphereeffect.clock

/** The existing subject mask, cropped to the face with a little room for motion. */
internal class ClockDepthGrid(
    private val box: ClockBoxRect,
    private val unitsWide: Float,
    private val unitsTall: Float,
    scene: ClockScene,
    view: ClockSceneViewport
) {
    private val cells = ByteArray(WIDTH * HEIGHT) { index ->
        val x = box.left + (index % WIDTH + 0.5f) / WIDTH * box.width
        val y = box.top + (index / WIDTH + 0.5f) / HEIGHT * box.height
        (scene.subjectAt(view.u(x), view.v(y)) * 255f + 0.5f).toInt().toByte()
    }

    fun row(y: Float): Int = ((y / unitsTall + PAD_TOP) / VERTICAL_SPAN * HEIGHT)
        .toInt().coerceIn(0, HEIGHT - 1) * WIDTH

    fun at(x: Float, row: Int): Int {
        val column = ((x / unitsWide + PAD_SIDE) / HORIZONTAL_SPAN * WIDTH)
            .toInt().coerceIn(0, WIDTH - 1)
        return cells[row + column].toInt() and 255
    }

    companion object {
        private const val WIDTH = 96
        private const val HEIGHT = 96
        private const val PAD_SIDE = 0.12f
        private const val PAD_TOP = 0.12f
        private const val VERTICAL_SPAN = 1.48f
        private const val HORIZONTAL_SPAN = 1f + PAD_SIDE * 2f

        fun build(box: ClockBoxRect, unitsWide: Float, unitsTall: Float, scene: ClockScene, view: ClockSceneViewport) =
            ClockDepthGrid(
                ClockBoxRect(
                    box.left - box.width * PAD_SIDE, box.top - box.height * PAD_TOP,
                    box.right + box.width * PAD_SIDE, box.top + box.height * (VERTICAL_SPAN - PAD_TOP)
                ), unitsWide, unitsTall, scene, view
            )
    }
}
