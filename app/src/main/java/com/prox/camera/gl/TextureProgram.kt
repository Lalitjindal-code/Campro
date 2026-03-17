package com.prox.camera.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.util.Log
import java.nio.FloatBuffer

/**
 * GL program for rendering OES (external) or 2D textures.
 */
class TextureProgram {
    companion object {
        private const val TAG = "TextureProgram"

        private const val VERTEX_SHADER = """
            uniform mat4 uMVPMatrix;
            uniform mat4 uTexMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTextureCoord = (uTexMatrix * aTextureCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER_EXT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """
    }

    private var programHandle: Int = 0
    private var muMVPMatrixLoc: Int = 0
    private var muTexMatrixLoc: Int = 0
    private var maPositionLoc: Int = 0
    private var maTextureCoordLoc: Int = 0

    init {
        programHandle = GlUtil.createProgram(VERTEX_SHADER, FRAGMENT_SHADER_EXT)
        if (programHandle == 0) {
            throw RuntimeException("Unable to create program")
        }

        maPositionLoc = GLES20.glGetAttribLocation(programHandle, "aPosition")
        GlUtil.checkGlError("glGetAttribLocation aPosition")
        maTextureCoordLoc = GLES20.glGetAttribLocation(programHandle, "aTextureCoord")
        GlUtil.checkGlError("glGetAttribLocation aTextureCoord")
        muMVPMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uMVPMatrix")
        GlUtil.checkGlError("glGetUniformLocation uMVPMatrix")
        muTexMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uTexMatrix")
        GlUtil.checkGlError("glGetUniformLocation uTexMatrix")
    }

    fun release() {
        GLES20.glDeleteProgram(programHandle)
        programHandle = -1
    }

    fun draw(
        mvpMatrix: FloatArray,
        vertexBuffer: FloatBuffer,
        firstVertex: Int,
        vertexCount: Int,
        coordsPerVertex: Int,
        vertexStride: Int,
        texMatrix: FloatArray,
        texBuffer: FloatBuffer,
        textureId: Int,
        texStride: Int
    ) {
        GlUtil.checkGlError("draw start")

        GLES20.glUseProgram(programHandle)
        GlUtil.checkGlError("glUseProgram")

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        GLES20.glUniformMatrix4fv(muMVPMatrixLoc, 1, false, mvpMatrix, 0)
        GlUtil.checkGlError("glUniformMatrix4fv")

        GLES20.glUniformMatrix4fv(muTexMatrixLoc, 1, false, texMatrix, 0)
        GlUtil.checkGlError("glUniformMatrix4fv")

        GLES20.glEnableVertexAttribArray(maPositionLoc)
        GlUtil.checkGlError("glEnableVertexAttribArray")
        GLES20.glVertexAttribPointer(
            maPositionLoc, coordsPerVertex, GLES20.GL_FLOAT, false,
            vertexStride, vertexBuffer
        )
        GlUtil.checkGlError("glVertexAttribPointer")

        GLES20.glEnableVertexAttribArray(maTextureCoordLoc)
        GlUtil.checkGlError("glEnableVertexAttribArray")
        GLES20.glVertexAttribPointer(
            maTextureCoordLoc, 2, GLES20.GL_FLOAT, false,
            texStride, texBuffer
        )
        GlUtil.checkGlError("glVertexAttribPointer")

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, firstVertex, vertexCount)
        GlUtil.checkGlError("glDrawArrays")

        GLES20.glDisableVertexAttribArray(maPositionLoc)
        GLES20.glDisableVertexAttribArray(maTextureCoordLoc)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        GLES20.glUseProgram(0)
    }
}
