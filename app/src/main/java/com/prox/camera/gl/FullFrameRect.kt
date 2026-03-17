package com.prox.camera.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Drawable for a full-screen rectangle. This is used to render a texture to the entire surface.
 */
class FullFrameRect(program: TextureProgram) {
    companion object {
        private val VERTICES = floatArrayOf(
            -1.0f, -1.0f, // 0 bottom left
            1.0f, -1.0f,  // 1 bottom right
            -1.0f, 1.0f,  // 2 top left
            1.0f, 1.0f    // 3 top right
        )

        private val TEX_COORDS = floatArrayOf(
            0.0f, 0.0f, // 0 bottom left
            1.0f, 0.0f, // 1 bottom right
            0.0f, 1.0f, // 2 top left
            1.0f, 1.0f  // 3 top right
        )
    }

    private val vertexBuffer: FloatBuffer = createFloatBuffer(VERTICES)
    private val texCoordBuffer: FloatBuffer = createFloatBuffer(TEX_COORDS)
    private val textureProgram: TextureProgram = program

    fun draw(textureId: Int, texMatrix: FloatArray) {
        textureProgram.draw(
            IDENT_MATRIX,
            vertexBuffer,
            0,
            4,
            2,
            2 * 4,
            texMatrix,
            texCoordBuffer,
            textureId,
            2 * 4
        )
    }

    private fun createFloatBuffer(coords: FloatArray): FloatBuffer {
        val bb = ByteBuffer.allocateDirect(coords.size * 4)
        bb.order(ByteOrder.nativeOrder())
        val fb = bb.asFloatBuffer()
        fb.put(coords)
        fb.position(0)
        return fb
    }

    companion object {
        private val IDENT_MATRIX = FloatArray(16).apply {
            android.opengl.Matrix.setIdentityM(this, 0)
        }
    }
}
