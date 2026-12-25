package com.mototube.app.stream

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender

// RootEncoder 2.5.4 binds the overlay texture on unit 0 in drawFilter.
// Its loader recycles the input. Give it only a transparent placeholder.
// Subsequent uploads read the canvas directly, while the producer is fenced.
class OverlayFilter : ImageObjectFilterRender() {
    val frames = FrameSlot<Bitmap>()
    @Volatile var uploadMicros = 0L
        private set
    @Volatile var needsFrame = true
        private set

    private var textureWidth = 0
    private var textureHeight = 0

    override fun drawFilter() {
        // The camera can deliver a frame before the worker paints anything.
        // Never bind RootEncoder's -1 sentinel as an actual GL texture.
        if (streamObjectTextureId[0] == -1) {
            super.setImage(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            textureWidth = 0
            textureHeight = 0
        }
        super.drawFilter()
        frames.consume { frame ->
            val start = System.nanoTime()
            if (textureWidth != frame.width || textureHeight != frame.height) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, frame, 0)
                textureWidth = frame.width
                textureHeight = frame.height
            } else {
                GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, frame)
            }
            needsFrame = false
            uploadMicros = (System.nanoTime() - start) / 1000L
        }
    }

    override fun release() {
        super.release()
        textureWidth = 0
        textureHeight = 0
        needsFrame = true
    }
}
