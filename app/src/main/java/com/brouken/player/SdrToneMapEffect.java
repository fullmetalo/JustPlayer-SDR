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
        return new SdrToneMapShaderProgram(useHdr);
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
                "  // Passage en espace linéaire (gamma 2.2)\n" +
                "  vec3 lin = pow(max(color.rgb, 0.0), vec3(2.2));\n" +
                "  // Boost proportionnel au target-peak (référence SDR = 203 nits)\n" +
                "  vec3 boosted = lin * uGain;\n" +
                "  // Compression douce des hautes lumières (évite de cramer les blancs)\n" +
                "  vec3 mapped = boosted / (1.0 + boosted * 0.35);\n" +
                "  mapped = clamp(mapped * 1.35, 0.0, 1.0);\n" +
                "  // Retour en gamma SDR\n" +
                "  vec3 sdr = pow(mapped, vec3(1.0 / 2.2));\n" +
                "  gl_FragColor = vec4(sdr, color.a);\n" +
                "}\n";

        private final GlProgram glProgram;

        public SdrToneMapShaderProgram(boolean useHdr) throws VideoFrameProcessingException {
            super(useHdr, 1);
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
            return new Size(inputWidth, inputHeight);
        }

        @Override
        public void drawFrame(int inputTexId, long presentationTimeUs)
                throws VideoFrameProcessingException {
            try {
                glProgram.use();
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0);
                // 203 nits = référence HDR->SDR standard. À 100 nits, gain = ~2.03x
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
