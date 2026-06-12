package com.facelock

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object FaceStore {
    private const val FILE_NAME = "face_reference.bin"

    fun save(context: Context, vector: FloatArray) {
        val buf = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.asFloatBuffer().put(vector)
        File(context.filesDir, FILE_NAME).writeBytes(buf.array())
    }

    fun load(context: Context): FloatArray? {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return null
        val buf = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val fb = buf.asFloatBuffer()
        return FloatArray(fb.remaining()).also { fb.get(it) }
    }

    fun hasReference(context: Context) = File(context.filesDir, FILE_NAME).exists()
}
