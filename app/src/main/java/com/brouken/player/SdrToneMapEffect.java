package com.brouken.player;

import android.content.Context;
import android.opengl.GLES20;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlProgram;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;
import androidx.media3.effect.GlShaderProgram;

@UnstableApi
public class SdrToneMapEffect implements GlEffect {

    // Plus la valeur est basse (ex: 100 nits), plus l'image est lumineuse (comme target-peak dans mpv)
    public static volatile float targetPeakNits = 100.0f;

    @Override
    public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
            throws VideoFrameProcessingException {
        return new SdrToneMapShaderProgram();
    }

    private static final class SdrToneMapShaderProgram extends BaseGlShaderProgram {
        private static final String VERTEX_SHADER =
                "attribute vec4 aFramePosition;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  gl_Position = aFramePosition;\n" +
                "  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;\n" +
                "}\n";

        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "uniform sampler2D uTexSampler;\n" +
                "uniform float uGain;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);\n" +
                "  vec3 c = max(color.rgb, 0.0);\n" +
                "  vec3 boosted = (c * c) * uGain;\n" +
                "  vec3 mapped = min((boosted / (1.0 + boosted * 0.35)) * 1.35, 1.0);\n" +
                "  gl_FragColor = vec4(sqrt(mapped), color.a);\n" +
                "}\n";

        private final GlProgram glProgram;

        public SdrToneMapShaderProgram() throws VideoFrameProcessingException {
            // false = sortie 8-bit SDR (2x moins de bande passante mémoire que le 16-bit HDR)
            // 2 = double-buffering pour éviter que le GPU n'attende entre deux images
            super(/* useHdr= */ false, /* texturePoolCapacity= */ 2);
            try {
                glProgram = new GlProgram(VERTEX_SHADER, FRAGMENT_SHADER);
                glProgram.setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE);
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }

        @Override
        public Size configure(int inputWidth, int inputHeight) {
            // Plafonne le rendu du shader à 1080p (4x moins de pixels à calculer sur la box)
            if (inputWidth > 1920) {
                int outHeight = Math.round(inputHeight * (1920f / inputWidth));
                return new Size(1920, outHeight);
            }
            return new Size(inputWidth, inputHeight);
        }

        @Override
        public void drawFrame(int inputTexId, long presentationTimeUs)
                throws VideoFrameProcessingException {
            try {
                glProgram.use();
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0);
                float gain = 203.0f / Math.max(40.0f, targetPeakNits);
                glProgram.setFloatUniform("uGain", gain);
                glProgram.bindAttributesAndUniforms();
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                GlUtil.checkGlError();
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }

        @Override
        public void release() throws VideoFrameProcessingException {
            super.release();
            try {
                glProgram.delete();
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }
    }
}
