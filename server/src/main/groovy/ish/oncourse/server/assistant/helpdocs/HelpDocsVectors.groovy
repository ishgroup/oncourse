/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Embedding vectors: cosine similarity, and the compact form they take in an index file (Base64 of little-endian
 * 32-bit floats).
 */
@CompileStatic
class HelpDocsVectors {

    /**
     * @return the vector scaled to length 1, or the zero vector as it is
     */
    static float[] normalize(float[] vector) {
        double sum = 0
        for (float v : vector) {
            sum += v * v
        }
        if (sum == 0d) {
            return vector
        }
        float norm = (float) Math.sqrt(sum)
        float[] result = new float[vector.length]
        for (int i = 0; i < vector.length; i++) {
            result[i] = (float) (vector[i] / norm)
        }
        return result
    }

    /**
     * @return cosine similarity from -1 to 1, or 0 if either vector is zero or they differ in length
     */
    static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0d
        }
        double dot = 0, na = 0, nb = 0
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return na == 0d || nb == 0d ? 0d : dot / Math.sqrt(na * nb)
    }

    static String encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (float v : vector) {
            buffer.putFloat(v)
        }
        return Base64.encoder.encodeToString(buffer.array())
    }

    static float[] decode(String encoded) {
        byte[] bytes = Base64.decoder.decode(encoded)
        if (bytes.length % 4 != 0) {
            throw new IllegalArgumentException('An embedding must be a whole number of 4-byte floats')
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        float[] vector = new float[bytes.length.intdiv(4) as int]
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat()
        }
        return vector
    }
}
